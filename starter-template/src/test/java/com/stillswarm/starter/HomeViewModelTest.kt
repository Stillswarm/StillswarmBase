package com.stillswarm.starter

import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.navigation.NavigationRequest
import com.stillswarm.base.testing.FakeBilling
import com.stillswarm.base.testing.FakeRemoteConfigSource
import com.stillswarm.base.testing.InMemoryPreferenceStore
import com.stillswarm.base.testing.RecordingTelemetry
import com.stillswarm.starter.config.AppConfigKeys
import com.stillswarm.starter.navigation.AboutDestination
import com.stillswarm.starter.navigation.PremiumDestination
import com.stillswarm.starter.navigation.SettingsDestination
import com.stillswarm.starter.ui.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
class HomeViewModelTest {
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
    fun reflectsRemoteConfigAndBillingEntitlement() = runTest {
        val remoteSource = FakeRemoteConfigSource(
            values = mapOf(
                AppConfigKeys.welcomeHeadline.name to "Hello Starter",
                AppConfigKeys.premiumBannerEnabled.name to "false",
                AppConfigKeys.freeDailyLimit.name to "12",
            ),
        )
        val configSession = ConfigSession(
            keys = AppConfigKeys.all,
            storage = InMemoryPreferenceStore(),
            remoteSource = remoteSource,
            fetchTimeoutMillis = 1_000L,
            namespace = "test_home",
        )
        configSession.start()

        val billing = FakeBilling()
        val telemetry = RecordingTelemetry()
        val coordinator = NavigationCoordinator()

        val viewModel = HomeViewModel(
            configSession = configSession,
            billing = billing,
            billingProductId = FakeBilling.PRODUCT_ID,
            telemetry = telemetry,
            navigator = coordinator,
        )

        assertEquals("Hello Starter", viewModel.state.value.remoteHeadline)
        assertFalse(viewModel.state.value.showPremiumBanner)
        assertEquals(12, viewModel.state.value.freeDailyLimit)
        assertFalse(viewModel.state.value.hasLifetimeAccess)

        billing.purchase()
        assertTrue(viewModel.state.value.hasLifetimeAccess)
    }

    @Test
    fun navigationActionsEmitRequestsAndTrackTelemetry() = runTest {
        val configSession = ConfigSession(
            keys = AppConfigKeys.all,
            storage = InMemoryPreferenceStore(),
            remoteSource = FakeRemoteConfigSource(),
            fetchTimeoutMillis = 1_000L,
            namespace = "test_nav",
        )
        val telemetry = RecordingTelemetry()
        val coordinator = NavigationCoordinator()
        val viewModel = HomeViewModel(
            configSession = configSession,
            billing = null,
            billingProductId = "",
            telemetry = telemetry,
            navigator = coordinator,
        )

        viewModel.openPremium()
        assertEquals(
            NavigationRequest.SwitchTab(PremiumDestination, popToRootOnReselect = false),
            coordinator.requests.first(),
        )
        viewModel.openSettings()
        assertEquals(
            NavigationRequest.SwitchTab(SettingsDestination, popToRootOnReselect = false),
            coordinator.requests.first(),
        )
        viewModel.openAbout()
        assertEquals(NavigationRequest.Navigate(AboutDestination), coordinator.requests.first())
        assertEquals(3, telemetry.events.size)
        assertEquals("home_action", telemetry.events.first().name)
    }
}
