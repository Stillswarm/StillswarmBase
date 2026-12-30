package com.stillswarm.base.notifications

import java.util.Calendar
import java.util.TimeZone

/** Action produced when reconciling a persisted notification after reboot/time/timezone changes. */
sealed interface ReconciliationAction {
    data object FireNowAndClear : ReconciliationAction
    data object DropExpired : ReconciliationAction
    data class ArmAlarm(val triggerAtMillis: Long) : ReconciliationAction
    data object ManagedByWorkManager : ReconciliationAction
}

/**
 * Pure JVM calculator for wall-clock trigger instants and system-event reconciliation.
 * Uses [Calendar] for minSdk 24 compatibility without requiring core library desugaring.
 */
object NotificationScheduleCalculator {
    private const val MAX_LOOKAHEAD_DAYS = 8

    fun nextWallClockTriggerMillis(
        hour: Int,
        minute: Int,
        daysOfWeek: Set<NotificationWeekday>,
        afterMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        require(hour in 0..23) { "hour must be in 0..23" }
        require(minute in 0..59) { "minute must be in 0..59" }
        require(daysOfWeek.isNotEmpty()) { "daysOfWeek must not be empty" }

        val allowedDays = daysOfWeek.map { it.calendarValue }.toSet()
        val candidate = Calendar.getInstance(timeZone).apply {
            timeInMillis = afterMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        repeat(MAX_LOOKAHEAD_DAYS) {
            val dayMatches = candidate.get(Calendar.DAY_OF_WEEK) in allowedDays
            if (dayMatches && candidate.timeInMillis > afterMillis) {
                return candidate.timeInMillis
            }
            candidate.add(Calendar.DAY_OF_YEAR, 1)
            candidate.set(Calendar.HOUR_OF_DAY, hour)
            candidate.set(Calendar.MINUTE, minute)
            candidate.set(Calendar.SECOND, 0)
            candidate.set(Calendar.MILLISECOND, 0)
        }

        error("Failed to compute next wall-clock trigger for hour=$hour, minute=$minute, days=$daysOfWeek")
    }

    fun reconcileOnSystemEvent(
        trigger: NotificationTrigger,
        storedNextTriggerAtMillis: Long?,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): ReconciliationAction =
        when (trigger) {
            is NotificationTrigger.WallClock -> {
                val next = nextWallClockTriggerMillis(
                    hour = trigger.hour,
                    minute = trigger.minute,
                    daysOfWeek = trigger.daysOfWeek,
                    afterMillis = nowMillis,
                    timeZone = timeZone,
                )
                ReconciliationAction.ArmAlarm(triggerAtMillis = next)
            }

            is NotificationTrigger.AtTime -> {
                if (trigger.flexible) {
                    ReconciliationAction.ManagedByWorkManager
                } else {
                    val target = storedNextTriggerAtMillis ?: trigger.triggerAtMillis
                    when {
                        target > nowMillis -> ReconciliationAction.ArmAlarm(triggerAtMillis = target)
                        nowMillis - target <= trigger.missedGraceWindowMillis -> ReconciliationAction.FireNowAndClear
                        else -> ReconciliationAction.DropExpired
                    }
                }
            }

            is NotificationTrigger.Periodic -> ReconciliationAction.ManagedByWorkManager
        }

    /** Computes a deterministic non-negative integer ID from a string identifier. */
    fun stableIntId(id: String): Int {
        var hash = HASH_INITIAL
        for (ch in id) {
            hash = hash * HASH_MULTIPLIER + ch.code
        }
        return hash and Int.MAX_VALUE
    }

    private const val HASH_INITIAL = 17
    private const val HASH_MULTIPLIER = 31
}
