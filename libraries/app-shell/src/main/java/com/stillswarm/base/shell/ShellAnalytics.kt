package com.stillswarm.base.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import com.stillswarm.base.telemetry.Analytics
import com.stillswarm.base.telemetry.NoOpTelemetry
import com.stillswarm.base.telemetry.TelemetryEvent
import com.stillswarm.base.telemetry.TelemetryValue

/** Stable IDs only. Never derive event parameters from labels, routes, report text or attachment data. */
enum class ShellAction(internal val id: String) {
    Feedback("feedback"),
    SubmitFeedback("submit_feedback"),
    ChooseScreenshot("choose_screenshot"),
    RemoveScreenshot("remove_screenshot"),
    FeedbackDetails("feedback_details"),
}

val LocalShellAnalytics = staticCompositionLocalOf<Analytics> { NoOpTelemetry }

@Composable
fun ShellImpression(action: ShellAction) {
    val analytics = LocalShellAnalytics.current
    LaunchedEffect(action) { analytics.record("shell_impression", action) }
}

fun Analytics.shellClick(action: ShellAction) = record("shell_click", action)

@Suppress("TooGenericExceptionCaught")
private fun Analytics.record(name: String, action: ShellAction) {
    try {
        if (!analyticsEnabled) return
        track(TelemetryEvent(name, mapOf("action" to TelemetryValue.Text(action.id))))
    } catch (_: Exception) {
        // A provider failure must never interrupt a user action.
    }
}
