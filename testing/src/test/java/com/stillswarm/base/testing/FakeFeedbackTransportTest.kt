package com.stillswarm.base.testing

import com.stillswarm.base.feedback.FeedbackCategory
import com.stillswarm.base.feedback.FeedbackTransportResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeFeedbackTransportTest {
    @Test
    fun recordsRequestsAndReplies() = runTest {
        val telemetry = RecordingTelemetry()
        telemetry.breadcrumb("hello")
        assertEquals(listOf("hello"), telemetry.recentBreadcrumbs())
        val transport = FakeFeedbackTransport(nextResult = FeedbackTransportResult.TransientFailure("offline"))
        val payload = com.stillswarm.base.feedback.FeedbackPayload(
            idempotencyKey = "k",
            createdAtEpochMillis = 1L,
            category = FeedbackCategory.Bug,
            message = "message long enough",
            diagnostics = com.stillswarm.base.feedback.FeedbackDiagnostics(
                applicationId = "a",
                versionName = "1",
                versionCode = 1L,
                sdkInt = 1,
                deviceTier = "mid",
                deviceModel = "m",
                ramClassMb = 1,
                localeTag = "en",
                currentRoute = "r",
                entitlementStatus = "none",
                configFlags = emptyMap(),
                breadcrumbs = emptyList(),
            ),
        )
        assertEquals(FeedbackTransportResult.TransientFailure("offline"), transport.send(payload))
        assertEquals(1, transport.requests.size)
        assertEquals("fake-token", FakeAttestationTokenProvider().token())
    }
}
