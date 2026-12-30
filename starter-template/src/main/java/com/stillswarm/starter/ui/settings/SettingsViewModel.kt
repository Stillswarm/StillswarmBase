package com.stillswarm.starter.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stillswarm.base.billing.Billing
import com.stillswarm.base.navigation.Navigator
import com.stillswarm.base.notifications.NotificationScheduler
import com.stillswarm.base.notifications.ScheduledNotification
import com.stillswarm.base.telemetry.Telemetry
import com.stillswarm.starter.data.AppPreferences
import com.stillswarm.starter.data.AppPreferencesRepository
import com.stillswarm.starter.data.ThemePreference
import com.stillswarm.starter.navigation.AboutDestination
import com.stillswarm.starter.navigation.PremiumDestination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: AppPreferencesRepository,
    private val telemetry: Telemetry,
    private val billing: Billing?,
    private val navigator: Navigator,
    private val notificationScheduler: NotificationScheduler,
    private val dailyReminder: ScheduledNotification,
) : ViewModel() {
    private val mutablePreferences = MutableStateFlow<AppPreferences?>(null)
    val preferences: StateFlow<AppPreferences?> = mutablePreferences.asStateFlow()

    private val mutableHasError = MutableStateFlow(false)
    val hasError: StateFlow<Boolean> = mutableHasError.asStateFlow()

    private var observerJob: Job? = null

    init {
        load()
    }

    fun load() {
        observerJob?.cancel()
        observerJob = perform {
            repository.observe().collect { current ->
                mutablePreferences.value = current
                mutableHasError.value = false
            }
        }
    }

    fun setTheme(theme: ThemePreference) = perform {
        repository.setTheme(theme)
    }

    fun setAnalyticsEnabled(enabled: Boolean) = perform {
        repository.setAnalyticsEnabled(enabled)
        telemetry.setAnalyticsEnabled(enabled)
    }

    fun setCrashReportingEnabled(enabled: Boolean) = perform {
        repository.setCrashReportingEnabled(enabled)
        telemetry.setCrashReportingEnabled(enabled)
    }

    fun setDailyReminderEnabled(enabled: Boolean) = perform {
        repository.setDailyReminderEnabled(enabled)
        if (enabled) {
            notificationScheduler.schedule(dailyReminder)
        } else {
            notificationScheduler.cancel(dailyReminder.id)
        }
    }

    fun restorePurchases() {
        val activeBilling = billing ?: return
        viewModelScope.launch { activeBilling.refresh() }
    }

    fun openPremium() = navigator.switchTab(tab = PremiumDestination, popToRootOnReselect = false)

    fun openAbout() = navigator.navigate(AboutDestination)

    fun back() = navigator.back()

    private fun perform(action: suspend () -> Unit): Job =
        viewModelScope.launch {
            try {
                action()
                mutableHasError.value = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableHasError.value = true
            }
        }
}
