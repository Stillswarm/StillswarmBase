package com.stillswarm.base.notifications

import java.util.Calendar

/** Importance level for a notification channel, mapped to Android NotificationManager constants. */
enum class NotificationImportance {
    MIN,
    LOW,
    DEFAULT,
    HIGH,
}

/** Declarative specification for an Android notification channel (API 26+). */
data class NotificationChannelSpec(
    val id: String,
    val name: String,
    val description: String? = null,
    val importance: NotificationImportance = NotificationImportance.DEFAULT,
) {
    init {
        require(id.isNotBlank()) { "Notification channel id must not be blank" }
        require(name.isNotBlank()) { "Notification channel name must not be blank" }
    }
}

/**
 * Alarm precision requested for AlarmManager-backed triggers.
 *
 * [EXACT_IF_PERMITTED] uses exact timing only when the consuming app declares
 * `SCHEDULE_EXACT_ALARM` and the user has granted it; otherwise it falls back
 * gracefully to [INEXACT] without crashing.
 */
enum class AlarmPrecision {
    INEXACT,
    EXACT_IF_PERMITTED,
}

/** Day of week values backed by [Calendar] constants for minSdk 24 compatibility. */
enum class NotificationWeekday(val calendarValue: Int) {
    SUNDAY(Calendar.SUNDAY),
    MONDAY(Calendar.MONDAY),
    TUESDAY(Calendar.TUESDAY),
    WEDNESDAY(Calendar.WEDNESDAY),
    THURSDAY(Calendar.THURSDAY),
    FRIDAY(Calendar.FRIDAY),
    SATURDAY(Calendar.SATURDAY),
    ;

    companion object {
        val all: Set<NotificationWeekday> = entries.toSet()

        fun fromCalendarValue(value: Int): NotificationWeekday? =
            entries.firstOrNull { it.calendarValue == value }
    }
}

/** Payload displayed when a notification is posted. */
data class NotificationContent(
    val channelId: String,
    val title: String,
    val body: String,
    val deepLinkUri: String? = null,
    val notificationId: Int? = null,
    val autoCancel: Boolean = true,
    val smallIconResId: Int? = null,
) {
    init {
        require(channelId.isNotBlank()) { "Notification channelId must not be blank" }
        require(title.isNotBlank()) { "Notification title must not be blank" }
    }
}

/** Scheduling trigger routed automatically between AlarmManager and WorkManager. */
sealed interface NotificationTrigger {
    /**
     * One-off notification trigger at [triggerAtMillis] (epoch ms).
     * When [flexible] is true, runs via WorkManager; otherwise via AlarmManager.
     */
    data class AtTime(
        val triggerAtMillis: Long,
        val precision: AlarmPrecision = AlarmPrecision.INEXACT,
        val flexible: Boolean = false,
        val missedGraceWindowMillis: Long = DEFAULT_MISSED_GRACE_WINDOW_MILLIS,
    ) : NotificationTrigger {
        init {
            require(missedGraceWindowMillis >= 0L) {
                "missedGraceWindowMillis must be non-negative"
            }
        }
    }

    /**
     * Recurring local wall-clock reminder (e.g. 9:00 AM daily or selected weekdays),
     * chained one alarm at a time via AlarmManager so DST/timezone transitions stay accurate.
     */
    data class WallClock(
        val hour: Int,
        val minute: Int,
        val daysOfWeek: Set<NotificationWeekday> = NotificationWeekday.all,
        val precision: AlarmPrecision = AlarmPrecision.INEXACT,
    ) : NotificationTrigger {
        init {
            require(hour in HOURS_RANGE) { "hour must be in 0..23, got $hour" }
            require(minute in MINUTES_RANGE) { "minute must be in 0..59, got $minute" }
            require(daysOfWeek.isNotEmpty()) { "daysOfWeek must not be empty" }
        }
    }

    /**
     * Flexible periodic background notification routed via WorkManager.
     * Android enforces a minimum repeat interval of 15 minutes.
     */
    data class Periodic(
        val intervalMinutes: Long,
        val initialDelayMinutes: Long = intervalMinutes,
    ) : NotificationTrigger {
        init {
            require(intervalMinutes >= MIN_PERIODIC_INTERVAL_MINUTES) {
                "intervalMinutes must be at least $MIN_PERIODIC_INTERVAL_MINUTES"
            }
            require(initialDelayMinutes >= 0L) {
                "initialDelayMinutes must be non-negative"
            }
        }
    }

    companion object {
        const val DEFAULT_MISSED_GRACE_WINDOW_MILLIS = 15 * 60 * 1_000L
        const val MIN_PERIODIC_INTERVAL_MINUTES = 15L
        private val HOURS_RANGE = 0..23
        private val MINUTES_RANGE = 0..59
    }
}

/** A scheduled notification keyed by a stable app-chosen [id]. */
data class ScheduledNotification(
    val id: String,
    val content: NotificationContent,
    val trigger: NotificationTrigger,
) {
    init {
        require(id.isNotBlank()) { "Scheduled notification id must not be blank" }
    }
}

/** Outcome of calling [NotificationScheduler.schedule]. */
sealed interface ScheduleResult {
    data class Scheduled(
        val nextTriggerAtMillis: Long?,
        val usedExactAlarm: Boolean,
    ) : ScheduleResult

    data class Invalid(val reason: String) : ScheduleResult
}

/** Non-PII lifecycle event types emitted to an optional [NotificationEventListener]. */
enum class NotificationEventType {
    POSTED,
    SKIPPED_PERMISSION,
    SCHEDULED,
    CANCELLED,
    DROPPED_STALE,
    RESCHEDULED,
}

/** Coarse telemetry event containing no title, body, or raw deep-link values. */
data class NotificationEvent(
    val type: NotificationEventType,
    val id: String,
    val detail: String? = null,
)

fun interface NotificationEventListener {
    fun onEvent(event: NotificationEvent)
}
