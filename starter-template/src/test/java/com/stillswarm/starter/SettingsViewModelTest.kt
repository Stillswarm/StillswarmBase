package com.stillswarm.starter

import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.ScheduledNotification
import com.stillswarm.base.testing.FakeBilling
import com.stillswarm.base.testing.FakeNotificationScheduler
import com.stillswarm.base.testing.InMemoryPreferenceStore
import com.stillswarm.base.testing.RecordingTelemetry
import com.stillswarm.starter.data.AppPreferencesRepository
import com.stillswarm.starter.data.ThemePreference
import com.stillswarm.starter.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testReminder = ScheduledNotification(
        id = "daily_checkin",
        content = NotificationContent(
            channelId = "reminders",
            title = "Daily check-in",
            body = "Reminder body",
        ),
        trigger = NotificationTrigger.WallClock(hour = 9, minute = 0),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun defaultsArePrivacyFirstAndUpdatesPersist() = runTest {
        val store = InMemoryPreferenceStore()
        val repository = AppPreferencesRepository(store)
        val telemetry = RecordingTelemetry()
        val scheduler = FakeNotificationScheduler()
        val viewModel = SettingsViewModel(
            repository = repository,
            telemetry = telemetry,
            billing = FakeBilling(),
            navigator = NavigationCoordinator(),
            notificationScheduler = scheduler,
            dailyReminder = testReminder,
        )

        val initial = requireNotNull(viewModel.preferences.value)
        assertEquals(ThemePreference.SYSTEM, initial.theme)
        assertFalse(initial.analyticsEnabled)
        assertFalse(initial.crashReportingEnabled)
        assertFalse(initial.dailyReminderEnabled)

        viewModel.setTheme(ThemePreference.DARK)
        viewModel.setAnalyticsEnabled(true)
        viewModel.setCrashReportingEnabled(true)
        viewModel.setDailyReminderEnabled(true)

        val updated = requireNotNull(viewModel.preferences.value)
        assertEquals(ThemePreference.DARK, updated.theme)
        assertTrue(updated.analyticsEnabled)
        assertTrue(updated.crashReportingEnabled)
        assertTrue(updated.dailyReminderEnabled)
        assertTrue(telemetry.analyticsEnabled)
        assertTrue(telemetry.crashReportingEnabled)
        assertEquals(listOf(testReminder), scheduler.currentScheduled())

        viewModel.setDailyReminderEnabled(false)
        assertFalse(requireNotNull(viewModel.preferences.value).dailyReminderEnabled)
        assertTrue(scheduler.currentScheduled().isEmpty())
        assertEquals(listOf(testReminder.id), scheduler.cancelledIds)
    }
}
