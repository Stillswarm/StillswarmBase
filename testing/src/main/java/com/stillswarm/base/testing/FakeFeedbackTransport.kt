package com.stillswarm.base.testing

import com.stillswarm.base.feedback.AttestationTokenProvider
import com.stillswarm.base.feedback.FeedbackPayload
import com.stillswarm.base.feedback.FeedbackTransport
import com.stillswarm.base.feedback.FeedbackTransportResult
import com.stillswarm.base.feedback.FeedbackResponse
import com.stillswarm.base.feedback.ScreenshotFeedbackTransport
import com.stillswarm.base.feedback.ScreenshotOutcome
import com.stillswarm.base.feedback.ScreenshotUpload

/** A payload captured by [FakeFeedbackTransport]. */
data class RecordedFeedbackRequest(val payload: FeedbackPayload)

/** In-memory [FeedbackTransport]; replies with [nextResult] and records every request. */
class FakeFeedbackTransport(
    @Volatile var nextResult: FeedbackTransportResult = FeedbackTransportResult.Delivered(issueNumber = 1),
) : ScreenshotFeedbackTransport {
    var screenshotOutcome: ScreenshotOutcome? = null
    var uploadCount: Int = 0
        private set

    override suspend fun screenshotsAvailable(): Boolean = screenshotOutcome != null

    override suspend fun requestUpload(payload: FeedbackPayload): FeedbackResponse {
        val result = send(payload)
        val upload = screenshotOutcome?.let { outcome ->
            ScreenshotUpload {
                uploadCount++
                outcome
            }
        }
        return FeedbackResponse(result, upload)
    }

    private val lock = Any()
    private val recorded = mutableListOf<RecordedFeedbackRequest>()

    val requests: List<RecordedFeedbackRequest>
        get() = synchronized(lock) { recorded.toList() }

    override suspend fun send(payload: FeedbackPayload): FeedbackTransportResult {
        synchronized(lock) { recorded += RecordedFeedbackRequest(payload) }
        return nextResult
    }
}

/** Returns a fixed token (or null to simulate unavailable attestation). */
class FakeAttestationTokenProvider(
    private val token: String? = "fake-token",
) : AttestationTokenProvider {
    override suspend fun token(): String? = token
}
