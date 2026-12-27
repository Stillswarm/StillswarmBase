package com.stillswarm.base.testing

import com.stillswarm.base.notifications.AlarmPrecision
import com.stillswarm.base.notifications.NotificationChannelSpec
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationScheduleCalculator
import com.stillswarm.base.notifications.NotificationScheduler
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.ScheduleResult
import com.stillswarm.base.notifications.ScheduledNotification
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.TimeZone

/** Deterministic in-memory [NotificationScheduler] for consumer JVM unit tests. */
class FakeNotificationScheduler(
    var permissionGranted: Boolean = true,
    var channelEnabled: Boolean = true,
    var exactAlarmsAllowed: Boolean = false,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
) : NotificationScheduler {
    private val mutableRegisteredChannels = mutableListOf<NotificationChannelSpec>()
    val registeredChannels: List<NotificationChannelSpec> get() = mutableRegisteredChannels.toList()

    private val mutablePosted = mutableListOf<Pair<String, NotificationContent>>()
    val posted: List<Pair<String, NotificationContent>> get() = mutablePosted.toList()

    private val mutableCancelledIds = mutableListOf<String>()
    val cancelledIds: List<String> get() = mutableCancelledIds.toList()

    private val scheduledMap = MutableStateFlow<Map<String, ScheduledNotification>>(emptyMap())

    var rescheduleCount: Int = 0
        private set

    override fun registerChannels(channels: List<NotificationChannelSpec>) {
        mutableRegisteredChannels.addAll(channels)
    }

    override fun hasPermission(): Boolean = permissionGranted

    override fun isChannelEnabled(channelId: String): Boolean = channelEnabled

    override fun canScheduleExactAlarms(): Boolean = exactAlarmsAllowed

    override fun postNow(
        id: String,
        content: NotificationContent,
    ): Boolean {
        if (!permissionGranted || !channelEnabled) return false
        mutablePosted.add(id to content)
        return true
    }

    override suspend fun schedule(notification: ScheduledNotification): ScheduleResult {
        val now = clock()
        return when (val trigger = notification.trigger) {
            is NotificationTrigger.AtTime -> {
                if (trigger.triggerAtMillis <= now) {
                    ScheduleResult.Invalid(reason = "triggerAtMillis must be in the future")
                } else {
                    scheduledMap.value = scheduledMap.value + (notification.id to notification)
                    ScheduleResult.Scheduled(
                        nextTriggerAtMillis = trigger.triggerAtMillis,
                        usedExactAlarm = !trigger.flexible &&
                            trigger.precision == AlarmPrecision.EXACT_IF_PERMITTED &&
                            exactAlarmsAllowed,
                    )
                }
            }

            is NotificationTrigger.WallClock -> {
                val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
                    hour = trigger.hour,
                    minute = trigger.minute,
                    daysOfWeek = trigger.daysOfWeek,
                    afterMillis = now,
                    timeZone = timeZoneProvider(),
                )
                scheduledMap.value = scheduledMap.value + (notification.id to notification)
                ScheduleResult.Scheduled(
                    nextTriggerAtMillis = next,
                    usedExactAlarm = trigger.precision == AlarmPrecision.EXACT_IF_PERMITTED && exactAlarmsAllowed,
                )
            }

            is NotificationTrigger.Periodic -> {
                scheduledMap.value = scheduledMap.value + (notification.id to notification)
                ScheduleResult.Scheduled(
                    nextTriggerAtMillis = null,
                    usedExactAlarm = false,
                )
            }
        }
    }

    override suspend fun cancel(id: String) {
        mutableCancelledIds.add(id)
        scheduledMap.value = scheduledMap.value - id
    }

    override suspend fun cancelAll() {
        mutableCancelledIds.addAll(scheduledMap.value.keys)
        scheduledMap.value = emptyMap()
    }

    override fun observeScheduled(): Flow<List<ScheduledNotification>> =
        scheduledMap.map { it.values.toList() }

    override suspend fun rescheduleAll() {
        rescheduleCount += 1
    }

    fun currentScheduled(): List<ScheduledNotification> = scheduledMap.value.values.toList()
}
