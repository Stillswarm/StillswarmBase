package com.stillswarm.base.testing

import com.stillswarm.base.feedback.AttestationTokenProvider
import com.stillswarm.base.feedback.FeedbackPayload
import com.stillswarm.base.feedback.FeedbackTransport
import com.stillswarm.base.feedback.FeedbackTransportResult

/** A payload captured by [FakeFeedbackTransport]. */
data class RecordedFeedbackRequest(val payload: FeedbackPayload)

/** In-memory [FeedbackTransport]; replies with [nextResult] and records every request. */
class FakeFeedbackTransport(
    @Volatile var nextResult: FeedbackTransportResult = FeedbackTransportResult.Delivered(issueNumber = 1),
) : FeedbackTransport {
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
