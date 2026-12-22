package com.stillswarm.base.feedback

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackSessionTest {
    private val draft = FeedbackDraft(category = FeedbackCategory.Bug, message = "The export button crashes the app")

    private fun session(
        transport: FeedbackTransport,
        maxQueueSize: Int = 10,
    ): FeedbackSession {
        var id = 0
        return FeedbackSession(
            storage = MapPreferenceStore(),
            transport = transport,
            diagnostics = testCollector(),
            namespace = "t",
            maxQueueSize = maxQueueSize,
            clock = { 1L },
            idGenerator = { "id-${id++}" },
        )
    }

    @Test
    fun invalidDraftIsNotSent() = runTest {
        val transport = ScriptedTransport(mutableListOf(FeedbackTransportResult.Delivered(1)))
        val result = session(transport).submit(draft.copy(message = "short"))
        assertEquals(FeedbackSubmitResult.InvalidDraft(listOf(FeedbackValidationIssue.MessageTooShort)), result)
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun deliveredReturnsIssueNumberAndSanitizesRouteIds() = runTest {
        val transport = ScriptedTransport(mutableListOf(FeedbackTransportResult.Delivered(12)))
        val result = session(transport).submit(draft)
        assertEquals(FeedbackSubmitResult.Sent(12), result)
        assertEquals("detail/[id]", transport.sent.single().diagnostics.currentRoute)
        assertEquals("mid", transport.sent.single().diagnostics.deviceTier)
    }

    @Test
    fun transientFailureQueuesAndFlushDelivers() = runTest {
        val transport =
            ScriptedTransport(
                mutableListOf(
                    FeedbackTransportResult.TransientFailure("offline"),
                    FeedbackTransportResult.Delivered(3),
                ),
            )
        val session = session(transport)
        assertEquals(FeedbackSubmitResult.QueuedOffline, session.submit(draft))
        assertEquals(1, session.state.value.pendingCount)
        assertEquals(1, session.flushPending())
        assertEquals(0, session.state.value.pendingCount)
    }

    @Test
    fun unavailableAttestationQueuesOfflineInsteadOfDroppingAs401() = runTest {
        val httpTransport =
            HttpUrlConnectionFeedbackTransport(
                relayBaseUrl = "https://relay.invalid",
                attestation = AttestationTokenProvider { null },
            )
        val session = session(httpTransport)
        assertEquals(FeedbackSubmitResult.QueuedOffline, session.submit(draft))
        assertEquals(1, session.state.value.pendingCount)
        // Cold-resume flush while attestation is still unavailable preserves the queued report:
        assertEquals(0, session.flushPending())
        assertEquals(1, session.state.value.pendingCount)
    }

    @Test
    fun permanentFailureIsRejectedAndNotQueued() = runTest {
        val transport = ScriptedTransport(mutableListOf(FeedbackTransportResult.PermanentFailure("http_404")))
        val session = session(transport)
        assertEquals(FeedbackSubmitResult.Rejected, session.submit(draft))
        assertEquals(0, session.state.value.pendingCount)
    }

    @Test
    fun queueIsBoundedDroppingOldest() = runTest {
        val transport = ScriptedTransport(mutableListOf(FeedbackTransportResult.TransientFailure("offline")))
        val session = session(transport, maxQueueSize = 2)
        repeat(3) { session.submit(draft) }
        assertEquals(2, session.state.value.pendingCount)
        assertEquals(0, session.flushPending())
        assertEquals(2, session.state.value.pendingCount)
    }
}
