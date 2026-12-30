package com.stillswarm.base.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NotificationScheduleCalculatorTest {

    @Test
    fun wallClockSameDayInFutureReturnsToday() {
        val tz = TimeZone.getTimeZone("UTC")
        val now = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 10, hour = 8, minute = 0)
        val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
            hour = 9,
            minute = 30,
            daysOfWeek = NotificationWeekday.all,
            afterMillis = now,
            timeZone = tz,
        )
        val expected = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 10, hour = 9, minute = 30)
        assertEquals(expected, next)
    }

    @Test
    fun wallClockPastOrEqualAdvancesToNextDay() {
        val tz = TimeZone.getTimeZone("UTC")
        val now = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 10, hour = 9, minute = 30)
        val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
            hour = 9,
            minute = 30,
            daysOfWeek = NotificationWeekday.all,
            afterMillis = now,
            timeZone = tz,
        )
        val expected = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 11, hour = 9, minute = 30)
        assertEquals(expected, next)
    }

    @Test
    fun wallClockRespectsWeekdayFilter() {
        val tz = TimeZone.getTimeZone("UTC")
        // 2026-03-10 is a Tuesday.
        val now = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 10, hour = 12, minute = 0)
        val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
            hour = 8,
            minute = 0,
            daysOfWeek = setOf(NotificationWeekday.MONDAY, NotificationWeekday.FRIDAY),
            afterMillis = now,
            timeZone = tz,
        )
        val expected = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 13, hour = 8, minute = 0)
        assertEquals(expected, next)
    }

    @Test
    fun wallClockAcrossSpringForwardDstKeepsLocalHour() {
        val tz = TimeZone.getTimeZone("America/New_York")
        // US DST starts Sunday March 8, 2026 at 02:00 EST -> 03:00 EDT.
        val beforeDst = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 7, hour = 10, minute = 0)
        val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
            hour = 9,
            minute = 0,
            daysOfWeek = NotificationWeekday.all,
            afterMillis = beforeDst,
            timeZone = tz,
        )
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertTrue(next > beforeDst)
    }

    @Test
    fun wallClockAcrossFallBackDstKeepsLocalHour() {
        val tz = TimeZone.getTimeZone("America/New_York")
        // US DST ends Sunday November 1, 2026 at 02:00 EDT -> 01:00 EST.
        val beforeFallback = millis(tz = tz, year = 2026, month = Calendar.OCTOBER, day = 31, hour = 10, minute = 0)
        val next = NotificationScheduleCalculator.nextWallClockTriggerMillis(
            hour = 9,
            minute = 0,
            daysOfWeek = NotificationWeekday.all,
            afterMillis = beforeFallback,
            timeZone = tz,
        )
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(1, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertTrue(next > beforeFallback)
    }

    @Test
    fun reconcileWallClockAlwaysRollsForward() {
        val tz = TimeZone.getTimeZone("UTC")
        val now = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 15, hour = 10, minute = 0)
        val staleStored = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 12, hour = 9, minute = 0)
        val action = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.WallClock(hour = 9, minute = 0),
            storedNextTriggerAtMillis = staleStored,
            nowMillis = now,
            timeZone = tz,
        )
        val expected = millis(tz = tz, year = 2026, month = Calendar.MARCH, day = 16, hour = 9, minute = 0)
        assertEquals(ReconciliationAction.ArmAlarm(triggerAtMillis = expected), action)
    }

    @Test
    fun reconcileAtTimeHandlesFutureGraceAndExpired() {
        val now = 1_000_000L
        val grace = 60_000L

        val futureAction = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.AtTime(triggerAtMillis = now + 5_000L, missedGraceWindowMillis = grace),
            storedNextTriggerAtMillis = now + 5_000L,
            nowMillis = now,
        )
        assertEquals(ReconciliationAction.ArmAlarm(triggerAtMillis = now + 5_000L), futureAction)

        val graceAction = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.AtTime(triggerAtMillis = now - 30_000L, missedGraceWindowMillis = grace),
            storedNextTriggerAtMillis = now - 30_000L,
            nowMillis = now,
        )
        assertEquals(ReconciliationAction.FireNowAndClear, graceAction)

        val expiredAction = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.AtTime(triggerAtMillis = now - 120_000L, missedGraceWindowMillis = grace),
            storedNextTriggerAtMillis = now - 120_000L,
            nowMillis = now,
        )
        assertEquals(ReconciliationAction.DropExpired, expiredAction)
    }

    @Test
    fun reconcileFlexibleAndPeriodicDelegateToWorkManager() {
        val flexible = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.AtTime(triggerAtMillis = 500L, flexible = true),
            storedNextTriggerAtMillis = 500L,
            nowMillis = 1_000L,
        )
        val periodic = NotificationScheduleCalculator.reconcileOnSystemEvent(
            trigger = NotificationTrigger.Periodic(intervalMinutes = 60L),
            storedNextTriggerAtMillis = null,
            nowMillis = 1_000L,
        )
        assertEquals(ReconciliationAction.ManagedByWorkManager, flexible)
        assertEquals(ReconciliationAction.ManagedByWorkManager, periodic)
    }

    private fun millis(
        tz: TimeZone,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long =
        Calendar.getInstance(tz).apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
}
