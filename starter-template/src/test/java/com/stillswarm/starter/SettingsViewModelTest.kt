package com.stillswarm.starter

import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.testing.FakeBilling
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
        val viewModel = SettingsViewModel(
            repository = repository,
            telemetry = telemetry,
            billing = FakeBilling(),
            navigator = NavigationCoordinator(),
        )

        val initial = requireNotNull(viewModel.preferences.value)
        assertEquals(ThemePreference.SYSTEM, initial.theme)
        assertFalse(initial.analyticsEnabled)
        assertFalse(initial.crashReportingEnabled)

        viewModel.setTheme(ThemePreference.DARK)
        viewModel.setAnalyticsEnabled(true)
        viewModel.setCrashReportingEnabled(true)

        val updated = requireNotNull(viewModel.preferences.value)
        assertEquals(ThemePreference.DARK, updated.theme)
        assertTrue(updated.analyticsEnabled)
        assertTrue(updated.crashReportingEnabled)
        assertTrue(telemetry.analyticsEnabled)
        assertTrue(telemetry.crashReportingEnabled)
    }
}
