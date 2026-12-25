package com.stillswarm.starter.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stillswarm.base.billing.Billing
import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.navigation.Navigator
import com.stillswarm.base.telemetry.Telemetry
import com.stillswarm.base.telemetry.TelemetryEvent
import com.stillswarm.base.telemetry.TelemetryValue
import com.stillswarm.starter.config.AppConfigKeys
import com.stillswarm.starter.navigation.AboutDestination
import com.stillswarm.starter.navigation.PremiumDestination
import com.stillswarm.starter.navigation.SettingsDestination
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val remoteHeadline: String = "",
    val showPremiumBanner: Boolean = true,
    val freeDailyLimit: Int = 5,
    val hasLifetimeAccess: Boolean = false,
)

class HomeViewModel(
    private val configSession: ConfigSession,
    private val billing: Billing?,
    private val billingProductId: String,
    private val telemetry: Telemetry,
    private val navigator: Navigator,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            configSession.state.collect { configState ->
                val snapshot = configState.snapshot
                mutableState.update { current ->
                    current.copy(
                        remoteHeadline = snapshot.get(AppConfigKeys.welcomeHeadline),
                        showPremiumBanner = snapshot.get(AppConfigKeys.premiumBannerEnabled),
                        freeDailyLimit = snapshot.get(AppConfigKeys.freeDailyLimit),
                    )
                }
            }
        }
        if (billing != null && billingProductId.isNotBlank()) {
            viewModelScope.launch {
                billing.state.collect { billingState ->
                    mutableState.update { current ->
                        current.copy(hasLifetimeAccess = billingProductId in billingState.ownedProductIds)
                    }
                }
            }
        }
    }

    fun openPremium() {
        trackAction(action = "open_premium")
        navigator.switchTab(tab = PremiumDestination, popToRootOnReselect = false)
    }

    fun openSettings() {
        trackAction(action = "open_settings")
        navigator.switchTab(tab = SettingsDestination, popToRootOnReselect = false)
    }

    fun openAbout() {
        trackAction(action = "open_about")
        navigator.navigate(AboutDestination)
    }

    private fun trackAction(action: String) {
        telemetry.track(
            TelemetryEvent(
                name = "home_action",
                parameters = mapOf("action" to TelemetryValue.Text(action)),
            ),
        )
    }
}
