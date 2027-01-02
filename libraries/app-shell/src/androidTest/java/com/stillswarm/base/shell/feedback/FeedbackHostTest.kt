package com.stillswarm.base.shell.feedback

import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.stillswarm.base.feedback.*
import com.stillswarm.base.shell.LocalShellAnalytics
import com.stillswarm.base.telemetry.*
import com.stillswarm.base.ui.StillswarmTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FeedbackHostTest {
    @get:Rule val compose = createComposeRule()
    private val events = mutableListOf<String>()
    private val analytics = object : Analytics by NoOpTelemetry {
        override val analyticsEnabled = true
        override fun track(event: TelemetryEvent) { events.add(event.name) }
    }

    private fun setup(transport: FeedbackTransport) {
        val session = FeedbackSession(
            storage = com.stillswarm.base.testing.InMemoryPreferenceStore(),
            transport = transport,
            diagnostics = FeedbackDiagnosticsCollector(
                metadata = AppBuildMetadata(
                    applicationId = "com.example.sample",
                    versionName = "1",
                    versionCode = 1L,
                ),
                deviceProvider = {
                    FeedbackDiagnosticsCollector.DeviceInfo(
                        sdkInt = 34,
                        model = "Sample",
                        ramClassMb = 4096,
                        isLowRamDevice = false,
                    )
                },
            ),
        )
        compose.setContent {
            StillswarmTheme {
                CompositionLocalProvider(LocalShellAnalytics provides analytics) {
                    FeedbackHost(session = session) {
                        LocalFeedbackController.current?.let { controller ->
                            TextButton(onClick = controller::show) { Text("Open") }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun disabledFeedbackHasNoEntryPoint() {
        setup(DisabledFeedbackTransport)
        compose.onNodeWithText("Open").assertDoesNotExist()
    }

    @Test
    fun pickerIsBugOnlyAndDetailsDoNotRepeatImpressions() {
        setup(com.stillswarm.base.testing.FakeFeedbackTransport().apply { screenshotOutcome = ScreenshotOutcome.Omitted })
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Add screenshot").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Idea").performScrollTo().performClick()
        compose.onNodeWithText("Add screenshot").assertDoesNotExist()
        compose.onNodeWithText("What’s included?").performScrollTo().performClick()
        compose.onNodeWithText("Includes app version", substring = true).assertExists()
        compose.runOnIdle { assertEquals(1, events.count { it == "shell_impression" }) }
    }

    @Test
    fun rejectedTextStaysEditableAndNeverClaimsSuccess() {
        setup(FeedbackTransport { FeedbackTransportResult.PermanentFailure("rejected") })
        compose.onNodeWithText("Open").performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Cannot save a tracker")
        compose.onNodeWithText("Send").performScrollTo().performClick()
        compose.onNodeWithText("Feedback could not be sent.").assertExists()
        compose.onNodeWithText("Cannot save a tracker").assertExists()
        compose.onNodeWithText("Thanks! Your feedback was sent.").assertDoesNotExist()
    }
}
