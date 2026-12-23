package com.stillswarm.starter

import com.stillswarm.base.feedback.AppBuildMetadata
import com.stillswarm.base.feedback.FeedbackCategory
import com.stillswarm.base.feedback.FeedbackDiagnosticsCollector
import com.stillswarm.base.feedback.FeedbackDraft
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.feedback.FeedbackSubmitResult
import com.stillswarm.base.testing.FakeFeedbackTransport
import com.stillswarm.base.testing.InMemoryPreferenceStore
import com.stillswarm.base.testing.RecordingTelemetry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackDiagnosticsWiringTest {
    @Test
    fun submitsSanitizedDiagnosticsAndBreadcrumbs() = runTest {
        val telemetry = RecordingTelemetry().apply {
            breadcrumb("Opened home")
        }
        val transport = FakeFeedbackTransport()
        val session = FeedbackSession(
            storage = InMemoryPreferenceStore(),
            transport = transport,
            diagnostics = FeedbackDiagnosticsCollector(
                metadata = AppBuildMetadata(
                    applicationId = "com.stillswarm.starter",
                    versionName = "0.1.0",
                    versionCode = 1L,
                ),
                deviceProvider = {
                    FeedbackDiagnosticsCollector.DeviceInfo(
                        sdkInt = 35,
                        model = "Pixel Test",
                        ramClassMb = 256,
                        isLowRamDevice = false,
                    )
                },
                routeProvider = { "settings?token=secret-value" },
                breadcrumbProvider = telemetry,
                configFlagsProvider = { mapOf("premium_banner_enabled" to "true") },
                entitlementProvider = { "free" },
            ),
            namespace = "test_feedback",
        )

        val result = session.submit(
            FeedbackDraft(
                category = FeedbackCategory.Bug,
                message = "The theme toggle took a moment to update.",
                contact = "",
            ),
        )

        assertTrue(result is FeedbackSubmitResult.Sent)
        val recorded = transport.requests.single().payload
        assertEquals("settings", recorded.diagnostics.currentRoute)
        assertEquals("free", recorded.diagnostics.entitlementStatus)
        assertEquals(mapOf("premium_banner_enabled" to "true"), recorded.diagnostics.configFlags)
        assertEquals(listOf("Opened home"), recorded.diagnostics.breadcrumbs)
    }
}
