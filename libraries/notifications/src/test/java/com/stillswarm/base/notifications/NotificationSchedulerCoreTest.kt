package com.stillswarm.base.notifications

import com.stillswarm.base.notifications.internal.AlarmSchedulerBackend
import com.stillswarm.base.notifications.internal.NotificationPosterBackend
import com.stillswarm.base.notifications.internal.NotificationSchedulerCore
import com.stillswarm.base.notifications.internal.NotificationStorage
import com.stillswarm.base.notifications.internal.WorkSchedulerBackend
import com.stillswarm.base.storage.PreferenceEditor
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NotificationSchedulerCoreTest {

    private class LocalMapPreferenceStore : PreferenceStore {
        private val state = MutableStateFlow<Map<String, Any>>(emptyMap())

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> observe(key: PreferenceKey<T>): Flow<T> =
            state.map { map -> (map[key.name] as? T) ?: key.defaultValue }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> get(key: PreferenceKey<T>): T =
            (state.value[key.name] as? T) ?: key.defaultValue

        override suspend fun <T : Any> set(key: PreferenceKey<T>, value: T) {
            state.value = state.value + (key.name to value)
        }

        override suspend fun <T : Any> remove(key: PreferenceKey<T>) {
            state.value = state.value - key.name
        }

        override suspend fun <T : Any> update(key: PreferenceKey<T>, transform: (T) -> T): T {
            val next = transform(get(key))
            set(key, next)
            return next
        }

        override suspend fun edit(block: PreferenceEditor.() -> Unit) {
            val mutable = state.value.toMutableMap()
            val editor = object : PreferenceEditor {
                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> get(key: PreferenceKey<T>): T =
                    (mutable[key.name] as? T) ?: key.defaultValue

                override fun <T : Any> set(key: PreferenceKey<T>, value: T) {
                    mutable[key.name] = value
                }

                override fun <T : Any> remove(key: PreferenceKey<T>) {
                    mutable.remove(key.name)
                }
            }
            editor.block()
            state.value = mutable
        }
    }

    private class RecordingAlarmBackend(
        var exactAllowed: Boolean = false,
    ) : AlarmSchedulerBackend {
        val scheduled = mutableListOf<Triple<String, Long, AlarmPrecision>>()
        val cancelled = mutableListOf<String>()

        override fun canScheduleExactAlarms(): Boolean = exactAllowed

        override fun scheduleAlarm(
            id: String,
            triggerAtMillis: Long,
            precision: AlarmPrecision,
        ): Boolean {
            scheduled.add(Triple(id, triggerAtMillis, precision))
            return precision == AlarmPrecision.EXACT_IF_PERMITTED && exactAllowed
        }

        override fun cancelAlarm(id: String) {
            cancelled.add(id)
        }
    }

    private class RecordingWorkBackend : WorkSchedulerBackend {
        val oneTime = mutableListOf<Pair<String, Long>>()
        val periodic = mutableListOf<Triple<String, Long, Long>>()
        val cancelled = mutableListOf<String>()

        override fun enqueueOneTime(id: String, delayMillis: Long) {
            oneTime.add(id to delayMillis)
        }

        override fun enqueuePeriodic(
            id: String,
            intervalMinutes: Long,
            initialDelayMinutes: Long,
        ) {
            periodic.add(Triple(id, intervalMinutes, initialDelayMinutes))
        }

        override fun cancelWork(id: String) {
            cancelled.add(id)
        }
    }

    private class RecordingPosterBackend(
        var allowed: Boolean = true,
    ) : NotificationPosterBackend {
        val posted = mutableListOf<Pair<String, NotificationContent>>()

        override fun registerChannels(channels: List<NotificationChannelSpec>) = Unit
        override fun hasPermission(): Boolean = allowed
        override fun isChannelEnabled(channelId: String): Boolean = allowed
        override fun post(id: String, content: NotificationContent): Boolean {
            if (!allowed) return false
            posted.add(id to content)
            return true
        }
    }

    private val utc = TimeZone.getTimeZone("UTC")
    private val sampleContent = NotificationContent(
        channelId = "reminders",
        title = "Check in",
        body = "Daily reminder body",
        deepLinkUri = "stillswarm://app/home",
    )

    @Test
    fun exactAlarmFallsBackGracefullyWhenNotPermitted() = runTest {
        val alarm = RecordingAlarmBackend(exactAllowed = false)
        val core = NotificationSchedulerCore(
            storage = NotificationStorage(LocalMapPreferenceStore()),
            poster = RecordingPosterBackend(),
            alarmBackend = alarm,
            workBackend = RecordingWorkBackend(),
            clock = { 1_000L },
            timeZoneProvider = { utc },
        )

        val result = core.schedule(
            ScheduledNotification(
                id = "one_off",
                content = sampleContent,
                trigger = NotificationTrigger.AtTime(
                    triggerAtMillis = 10_000L,
                    precision = AlarmPrecision.EXACT_IF_PERMITTED,
                ),
            ),
        )

        assertTrue(result is ScheduleResult.Scheduled)
        assertFalse((result as ScheduleResult.Scheduled).usedExactAlarm)
        assertEquals(1, alarm.scheduled.size)
    }

    @Test
    fun wallClockReArmsNextOccurrenceEvenWhenPermissionRevoked() = runTest {
        val now = Calendar.getInstance(utc).apply {
            set(2026, Calendar.MARCH, 10, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val alarm = RecordingAlarmBackend()
        val poster = RecordingPosterBackend(allowed = false)
        val events = mutableListOf<NotificationEvent>()
        val core = NotificationSchedulerCore(
            storage = NotificationStorage(LocalMapPreferenceStore()),
            poster = poster,
            alarmBackend = alarm,
            workBackend = RecordingWorkBackend(),
            eventListener = NotificationEventListener { events.add(it) },
            clock = { now },
            timeZoneProvider = { utc },
        )

        core.schedule(
            ScheduledNotification(
                id = "daily",
                content = sampleContent,
                trigger = NotificationTrigger.WallClock(hour = 9, minute = 0),
            ),
        )
        alarm.scheduled.clear()

        core.onAlarmFired("daily")

        assertTrue(poster.posted.isEmpty())
        assertEquals(1, alarm.scheduled.size)
        assertTrue(events.any { it.type == NotificationEventType.SKIPPED_PERMISSION })
        assertEquals(1, core.observeScheduled().first().size)
    }

    @Test
    fun periodicAndFlexibleOneOffRouteToWorkManager() = runTest {
        val alarm = RecordingAlarmBackend()
        val work = RecordingWorkBackend()
        val core = NotificationSchedulerCore(
            storage = NotificationStorage(LocalMapPreferenceStore()),
            poster = RecordingPosterBackend(),
            alarmBackend = alarm,
            workBackend = work,
            clock = { 1_000L },
            timeZoneProvider = { utc },
        )

        core.schedule(
            ScheduledNotification(
                id = "flex",
                content = sampleContent,
                trigger = NotificationTrigger.AtTime(triggerAtMillis = 61_000L, flexible = true),
            ),
        )
        core.schedule(
            ScheduledNotification(
                id = "periodic",
                content = sampleContent,
                trigger = NotificationTrigger.Periodic(intervalMinutes = 30L),
            ),
        )

        assertTrue(alarm.scheduled.isEmpty())
        assertEquals(listOf("flex" to 60_000L), work.oneTime)
        assertEquals(listOf(Triple("periodic", 30L, 30L)), work.periodic)
    }

    @Test
    fun cancelIsIdempotentAndRemovesPersistedEntry() = runTest {
        val storage = NotificationStorage(LocalMapPreferenceStore())
        val core = NotificationSchedulerCore(
            storage = storage,
            poster = RecordingPosterBackend(),
            alarmBackend = RecordingAlarmBackend(),
            workBackend = RecordingWorkBackend(),
            clock = { 1_000L },
            timeZoneProvider = { utc },
        )

        core.schedule(
            ScheduledNotification(
                id = "daily",
                content = sampleContent,
                trigger = NotificationTrigger.WallClock(hour = 9, minute = 0),
            ),
        )
        core.cancel("daily")
        core.cancel("daily")

        assertTrue(core.observeScheduled().first().isEmpty())
    }
}
