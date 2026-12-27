package com.stillswarm.starter.data

import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    companion object {
        fun fromStored(value: String): ThemePreference =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

data class AppPreferences(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val analyticsEnabled: Boolean = false,
    val crashReportingEnabled: Boolean = false,
    val dailyReminderEnabled: Boolean = false,
)

class AppPreferencesRepository(private val store: PreferenceStore) {
    private val themeKey = PreferenceKey.string(
        name = "app.theme",
        defaultValue = ThemePreference.SYSTEM.name,
    )
    private val analyticsKey = PreferenceKey.boolean(
        name = "app.analytics_enabled",
        defaultValue = false,
    )
    private val crashReportingKey = PreferenceKey.boolean(
        name = "app.crash_reporting_enabled",
        defaultValue = false,
    )
    private val dailyReminderKey = PreferenceKey.boolean(
        name = "app.daily_reminder_enabled",
        defaultValue = false,
    )

    fun observe(): Flow<AppPreferences> =
        combine(
            store.observe(themeKey),
            store.observe(analyticsKey),
            store.observe(crashReportingKey),
            store.observe(dailyReminderKey),
        ) { themeName, analyticsEnabled, crashReportingEnabled, dailyReminderEnabled ->
            AppPreferences(
                theme = ThemePreference.fromStored(themeName),
                analyticsEnabled = analyticsEnabled,
                crashReportingEnabled = crashReportingEnabled,
                dailyReminderEnabled = dailyReminderEnabled,
            )
        }

    suspend fun setTheme(theme: ThemePreference) {
        store.set(themeKey, theme.name)
    }

    suspend fun setAnalyticsEnabled(enabled: Boolean) {
        store.set(analyticsKey, enabled)
    }

    suspend fun setCrashReportingEnabled(enabled: Boolean) {
        store.set(crashReportingKey, enabled)
    }

    suspend fun setDailyReminderEnabled(enabled: Boolean) {
        store.set(dailyReminderKey, enabled)
    }
}
