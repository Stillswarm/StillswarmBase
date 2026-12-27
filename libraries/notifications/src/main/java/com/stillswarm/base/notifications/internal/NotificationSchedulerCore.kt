package com.stillswarm.base.notifications.internal

import com.stillswarm.base.notifications.NotificationChannelSpec
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationEvent
import com.stillswarm.base.notifications.NotificationEventListener
import com.stillswarm.base.notifications.NotificationEventType
import com.stillswarm.base.notifications.NotificationScheduleCalculator
import com.stillswarm.base.notifications.NotificationScheduler
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.ReconciliationAction
import com.stillswarm.base.notifications.ScheduleResult
import com.stillswarm.base.notifications.ScheduledNotification
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.TimeZone

internal interface NotificationPosterBackend {
    fun registerChannels(channels: List<NotificationChannelSpec>)
    fun hasPermission(): Boolean
    fun isChannelEnabled(channelId: String): Boolean
    fun post(id: String, content: NotificationContent): Boolean
}

internal class NotificationSchedulerCore(
    private val storage: NotificationStorage,
    private val poster: NotificationPosterBackend,
    private val alarmBackend: AlarmSchedulerBackend,
    private val workBackend: WorkSchedulerBackend,
    private val eventListener: NotificationEventListener? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
) : NotificationScheduler {

    override fun registerChannels(channels: List<NotificationChannelSpec>) {
        poster.registerChannels(channels)
    }

    override fun hasPermission(): Boolean = poster.hasPermission()

    override fun isChannelEnabled(channelId: String): Boolean = poster.isChannelEnabled(channelId)

    override fun canScheduleExactAlarms(): Boolean = alarmBackend.canScheduleExactAlarms()

    override fun postNow(
        id: String,
        content: NotificationContent,
    ): Boolean {
        val posted = poster.post(id = id, content = content)
        emit(
            type = if (posted) NotificationEventType.POSTED else NotificationEventType.SKIPPED_PERMISSION,
            id = id,
            detail = "immediate",
        )
        return posted
    }

    override suspend fun schedule(notification: ScheduledNotification): ScheduleResult {
        val now = clock()
        val timeZone = timeZoneProvider()

        // Cancel any previous work/alarm under the same ID before registering the new trigger.
        alarmBackend.cancelAlarm(notification.id)
        workBackend.cancelWork(notification.id)

        return when (val trigger = notification.trigger) {
            is NotificationTrigger.AtTime -> {
                if (trigger.triggerAtMillis <= now) {
                    return ScheduleResult.Invalid(reason = "triggerAtMillis must be in the future")
                }
                storage.upsert(notification.toStored(nextTriggerAtMillis = trigger.triggerAtMillis))
                if (trigger.flexible) {
                    workBackend.enqueueOneTime(
                        id = notification.id,
                        delayMillis = trigger.triggerAtMillis - now,
                    )
                    emit(type = NotificationEventType.SCHEDULED, id = notification.id, detail = "work_one_time")
                    ScheduleResult.Scheduled(
                        nextTriggerAtMillis = trigger.triggerAtMillis,
                        usedExactAlarm = false,
                    )
                } else {
                    val usedExact = alarmBackend.scheduleAlarm(
                        id = notification.id,
                        triggerAtMillis = trigger.triggerAtMillis,
                        precision = trigger.precision,
                    )
                    emit(
                        type = NotificationEventType.SCHEDULED,
                        id = notification.id,
                        detail = if (usedExact) "alarm_exact" else "alarm_inexact",
                    )
                    ScheduleResult.Scheduled(
                        nextTriggerAtMillis = trigger.triggerAtMillis,
                        usedExactAlarm = usedExact,
                    )
                }
            }

            is NotificationTrigger.WallClock -> {
                val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
                    hour = trigger.hour,
                    minute = trigger.minute,
                    daysOfWeek = trigger.daysOfWeek,
                    afterMillis = now,
                    timeZone = timeZone,
                )
                storage.upsert(notification.toStored(nextTriggerAtMillis = next))
                val usedExact = alarmBackend.scheduleAlarm(
                    id = notification.id,
                    triggerAtMillis = next,
                    precision = trigger.precision,
                )
                emit(
                    type = NotificationEventType.SCHEDULED,
                    id = notification.id,
                    detail = if (usedExact) "wall_clock_exact" else "wall_clock_inexact",
                )
                ScheduleResult.Scheduled(
                    nextTriggerAtMillis = next,
                    usedExactAlarm = usedExact,
                )
            }

            is NotificationTrigger.Periodic -> {
                storage.upsert(notification.toStored(nextTriggerAtMillis = null))
                workBackend.enqueuePeriodic(
                    id = notification.id,
                    intervalMinutes = trigger.intervalMinutes,
                    initialDelayMinutes = trigger.initialDelayMinutes,
                )
                emit(type = NotificationEventType.SCHEDULED, id = notification.id, detail = "work_periodic")
                ScheduleResult.Scheduled(
                    nextTriggerAtMillis = null,
                    usedExactAlarm = false,
                )
            }
        }
    }

    override suspend fun cancel(id: String) {
        alarmBackend.cancelAlarm(id)
        workBackend.cancelWork(id)
        storage.remove(id)
        emit(type = NotificationEventType.CANCELLED, id = id, detail = null)
    }

    override suspend fun cancelAll() {
        val records = storage.getAll()
        records.forEach { record ->
            alarmBackend.cancelAlarm(record.id)
            workBackend.cancelWork(record.id)
            emit(type = NotificationEventType.CANCELLED, id = record.id, detail = "cancel_all")
        }
        storage.clear()
    }

    override fun observeScheduled(): Flow<List<ScheduledNotification>> =
        storage.observeRecords().map { records ->
            records.mapNotNull { it.toDomain() }
        }

    override suspend fun rescheduleAll() {
        val now = clock()
        val timeZone = timeZoneProvider()
        val records = storage.getAll()
        records.forEach { record ->
            val domain = record.toDomain()
            if (domain == null) {
                storage.remove(record.id)
                return@forEach
            }
            val action = NotificationScheduleCalculator.reconcileOnSystemEvent(
                trigger = domain.trigger,
                storedNextTriggerAtMillis = record.nextTriggerAtMillis,
                nowMillis = now,
                timeZone = timeZone,
            )
            when (action) {
                is ReconciliationAction.ArmAlarm -> {
                    val precision = when (val t = domain.trigger) {
                        is NotificationTrigger.AtTime -> t.precision
                        is NotificationTrigger.WallClock -> t.precision
                        is NotificationTrigger.Periodic -> return@forEach
                    }
                    storage.updateNextTrigger(id = domain.id, nextTriggerAtMillis = action.triggerAtMillis)
                    alarmBackend.scheduleAlarm(
                        id = domain.id,
                        triggerAtMillis = action.triggerAtMillis,
                        precision = precision,
                    )
                    emit(type = NotificationEventType.RESCHEDULED, id = domain.id, detail = "armed")
                }

                ReconciliationAction.FireNowAndClear -> {
                    val posted = poster.post(id = domain.id, content = domain.content)
                    storage.remove(domain.id)
                    emit(
                        type = if (posted) NotificationEventType.POSTED else NotificationEventType.SKIPPED_PERMISSION,
                        id = domain.id,
                        detail = "grace_fire",
                    )
                }

                ReconciliationAction.DropExpired -> {
                    storage.remove(domain.id)
                    emit(type = NotificationEventType.DROPPED_STALE, id = domain.id, detail = "expired_one_off")
                }

                ReconciliationAction.ManagedByWorkManager -> Unit
            }
        }
    }

    suspend fun onAlarmFired(id: String) {
        val record = storage.getById(id) ?: return
        val domain = record.toDomain()
        if (domain == null) {
            storage.remove(id)
            return
        }

        val posted = poster.post(id = domain.id, content = domain.content)
        emit(
            type = if (posted) NotificationEventType.POSTED else NotificationEventType.SKIPPED_PERMISSION,
            id = domain.id,
            detail = "alarm",
        )

        // Always advance recurring wall-clock reminders even if permission was temporarily revoked,
        // so re-enabling notifications in OS settings resumes delivery automatically.
        when (val trigger = domain.trigger) {
            is NotificationTrigger.WallClock -> {
                val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
                    hour = trigger.hour,
                    minute = trigger.minute,
                    daysOfWeek = trigger.daysOfWeek,
                    afterMillis = clock(),
                    timeZone = timeZoneProvider(),
                )
                storage.updateNextTrigger(id = domain.id, nextTriggerAtMillis = next)
                alarmBackend.scheduleAlarm(
                    id = domain.id,
                    triggerAtMillis = next,
                    precision = trigger.precision,
                )
            }

            is NotificationTrigger.AtTime,
            is NotificationTrigger.Periodic,
            -> storage.remove(domain.id)
        }
    }

    suspend fun onWorkTriggered(id: String) {
        val record = storage.getById(id) ?: return
        val domain = record.toDomain()
        if (domain == null) {
            storage.remove(id)
            return
        }

        val posted = poster.post(id = domain.id, content = domain.content)
        emit(
            type = if (posted) NotificationEventType.POSTED else NotificationEventType.SKIPPED_PERMISSION,
            id = domain.id,
            detail = "work",
        )

        if (domain.trigger is NotificationTrigger.AtTime) {
            storage.remove(domain.id)
        }
    }

    private fun emit(
        type: NotificationEventType,
        id: String,
        detail: String?,
    ) {
        eventListener?.onEvent(
            NotificationEvent(
                type = type,
                id = id,
                detail = detail,
            ),
        )
    }
}
