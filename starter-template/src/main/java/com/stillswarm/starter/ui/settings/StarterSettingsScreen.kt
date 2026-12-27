package com.stillswarm.starter.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.shell.notifications.NotificationReminderRows
import com.stillswarm.base.shell.pages.SettingsActionRow
import com.stillswarm.base.shell.pages.SettingsScreen
import com.stillswarm.base.shell.pages.SettingsSection
import com.stillswarm.base.shell.pages.SettingsSwitchRow
import com.stillswarm.starter.R
import com.stillswarm.starter.data.ThemePreference
import com.stillswarm.starter.di.StarterNotifications

@Composable
fun StarterSettingsScreen(
    viewModel: SettingsViewModel,
    billingConfigured: Boolean,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val hasError by viewModel.hasError.collectAsStateWithLifecycle()

    SettingsScreen(
        onBack = viewModel::back,
        modifier = modifier,
        bottomBar = bottomBar,
    ) {
        if (hasError) {
            item {
                Text(text = stringResource(R.string.settings_error))
                SettingsActionRow(
                    title = stringResource(R.string.action_retry),
                    onClick = viewModel::load,
                )
            }
        }
        val current = preferences
        if (current == null) {
            item { Text(text = stringResource(R.string.settings_loading)) }
        } else {
            item {
                SettingsSection(
                    title = stringResource(R.string.settings_section_appearance),
                ) {
                    val nextTheme = when (current.theme) {
                        ThemePreference.SYSTEM -> ThemePreference.LIGHT
                        ThemePreference.LIGHT -> ThemePreference.DARK
                        ThemePreference.DARK -> ThemePreference.SYSTEM
                    }
                    val themeLabel = stringResource(
                        when (current.theme) {
                            ThemePreference.SYSTEM -> R.string.settings_theme_system
                            ThemePreference.LIGHT -> R.string.settings_theme_light
                            ThemePreference.DARK -> R.string.settings_theme_dark
                        },
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.settings_theme_title),
                        onClick = { viewModel.setTheme(nextTheme) },
                        summary = themeLabel,
                    )
                }
            }
            item {
                SettingsSection(
                    title = stringResource(R.string.settings_section_privacy),
                ) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_analytics_title),
                        checked = current.analyticsEnabled,
                        onCheckedChange = viewModel::setAnalyticsEnabled,
                        summary = stringResource(R.string.settings_analytics_summary),
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_crash_title),
                        checked = current.crashReportingEnabled,
                        onCheckedChange = viewModel::setCrashReportingEnabled,
                        summary = stringResource(R.string.settings_crash_summary),
                    )
                }
            }
            item {
                SettingsSection(
                    title = stringResource(R.string.settings_section_notifications),
                ) {
                    NotificationReminderRows(
                        title = stringResource(R.string.settings_daily_reminder_title),
                        checked = current.dailyReminderEnabled,
                        onCheckedChange = viewModel::setDailyReminderEnabled,
                        summary = stringResource(R.string.settings_daily_reminder_summary),
                        channelId = StarterNotifications.REMINDERS_CHANNEL_ID,
                    )
                }
            }
        }
        item {
            SettingsSection(
                title = stringResource(R.string.settings_section_purchases),
            ) {
                SettingsActionRow(
                    title = stringResource(R.string.action_upgrade),
                    onClick = viewModel::openPremium,
                    summary = stringResource(R.string.settings_upgrade_summary),
                )
                if (billingConfigured) {
                    SettingsActionRow(
                        title = stringResource(R.string.action_restore_purchases),
                        onClick = viewModel::restorePurchases,
                        summary = stringResource(R.string.settings_restore_summary),
                    )
                }
            }
        }
        item {
            SettingsSection(
                title = stringResource(R.string.settings_section_information),
            ) {
                SettingsActionRow(
                    title = stringResource(R.string.action_open_about),
                    onClick = viewModel::openAbout,
                )
            }
        }
    }
}
