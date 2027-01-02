package com.example.stillswarmbase

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.stillswarm.base.ui.components.AppPickerField
import com.stillswarm.base.ui.components.AppTimePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material3.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.shell.pages.*

@Composable
internal fun DemoSettingsPage(
    model: DemoSettingsViewModel,
    onBack: () -> Unit,
    onAbout: () -> Unit,
    bottomBar: @Composable () -> Unit = {},
) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as? DemoApplication
    var open by rememberSaveable { mutableStateOf(false) }
    var hour by rememberSaveable { mutableStateOf(9) }
    var minute by rememberSaveable { mutableStateOf(0) }
    if (open) {
        AppTimePickerDialog(
            title = "Choose time",
            hour = hour,
            minute = minute,
            onDismiss = { open = false },
        ) { h, m ->
            hour = h
            minute = m
            open = false
        }
    }
    SettingsScreen(
        onBack = onBack,
        bottomBar = bottomBar,
    ) {
        error?.let { message ->
            item {
                Text(text = message)
                SettingsActionRow(
                    title = "Retry",
                    onClick = model::load,
                )
            }
        }
        if (app != null && BuildConfig.FEEDBACK_RELAY_URL.isBlank()) {
            item {
                SettingsSection(title = "Local feedback demo") {
                    SettingsSwitchRow(
                        title = "Simulate screenshot failure",
                        checked = app.simulateImageFailure,
                        onCheckedChange = { app.simulateImageFailure = it },
                        summary = "Reports and images stay on this device.",
                    )
                }
            }
        }
        item {
            AppPickerField(
                label = "Time picker demo",
                value = "$hour:" + minute.toString().padStart(2, '0'),
                icon = Icons.Rounded.Edit,
            ) { open = true }
        }
        val current = settings
        if (current == null) item { Text(text = "Loading settings…") }
        else item {
            SettingsSection(
                title = "Appearance",
            ) {
                SettingsSwitchRow(
                    title = "Dark theme",
                    checked = current.dark,
                    onCheckedChange = model::setDark,
                )
                SettingsSwitchRow(
                    title = "App colours",
                    checked = current.branded,
                    onCheckedChange = model::setBranded,
                    summary = "Applies to the component gallery. Shared pages keep the base colours.",
                )
            }
        }
        item {
            SettingsSection(
                title = "Information",
            ) {
                SettingsActionRow(
                    title = "About",
                    onClick = onAbout,
                )
            }
        }
    }
}
