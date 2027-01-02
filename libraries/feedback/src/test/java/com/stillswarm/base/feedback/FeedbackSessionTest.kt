package com.stillswarm.base.feedback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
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
    fun imageFailureNeverRetriesOrRejectsDeliveredText() = runTest {
        val transport = ImageTransport()
        val session = session(transport)
        val receipt = session.submitReport(draft, true)
        assertEquals(FeedbackSubmitResult.Sent(5), receipt.result)
        assertEquals(0, transport.uploads)
        repeat(2) { assertEquals(ScreenshotOutcome.Omitted, receipt.attach(shot)) }
        assertEquals(1, transport.uploads)
        assertEquals(1, transport.sent.size)
        assertEquals(0, session.flushPending())
    }

    @Test
    fun offlineRetryUsesOriginalIdAndTextOnly() = runTest {
        val transport = ImageTransport()
        transport.result = FeedbackTransportResult.TransientFailure("offline")
        val session = session(transport)
        val receipt = session.submitReport(draft, true)
        assertEquals(FeedbackSubmitResult.QueuedOffline, receipt.result)
        assertEquals(ScreenshotOutcome.Omitted, receipt.attach(shot))
        transport.result = FeedbackTransportResult.Delivered(6)
        assertEquals(1, session.flushPending())
        assertEquals(transport.sent.first(), transport.sent.last())
        assertEquals(1, transport.requests)
        assertEquals(0, transport.uploads)
    }

    @Test
    fun noGrantOrUnsupportedTransportStillSendsText() = runTest {
        val transport = ImageTransport()
        val idea = session(transport).submitReport(draft.copy(category = FeedbackCategory.Ux), true)
        assertEquals(FeedbackSubmitResult.Sent(5), idea.result)
        assertEquals(ScreenshotOutcome.Omitted, idea.attach(shot))
        assertEquals(0, transport.requests)
        val legacy = session(FeedbackTransport { transport.result }).submitReport(draft, true)
        assertEquals(FeedbackSubmitResult.Sent(5), legacy.result)
        assertEquals(ScreenshotOutcome.Omitted, legacy.attach(shot))
    }

    @Test
    fun timeoutOrLostResponseDoesNotResendText() = runTest {
        val transport = ImageTransport()
        val session = session(transport)
        transport.action = {
            delay(12_000)
            ScreenshotOutcome.Stored
        }
        assertEquals(ScreenshotOutcome.Unconfirmed, session.submitReport(draft, true).attach(shot))
        transport.action = { error("lost response") }
        assertEquals(ScreenshotOutcome.Unconfirmed, session.submitReport(draft, true).attach(shot))
        transport.action = { throw CancellationException() }
        val cancelled = runCatching { session.submitReport(draft, true).attach(shot) }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(0, session.state.value.pendingCount)
    }

    @Test
    fun uploadRunsOutsideQueueLock() = runTest {
        val transport = ImageTransport()
        val session = session(transport)
        transport.action = {
            session.flushPending()
            ScreenshotOutcome.Stored
        }
        assertEquals(ScreenshotOutcome.Stored, session.submitReport(draft, true).attach(shot))
    }

    @Test
    fun disabledSessionCannotAcknowledgeOrDiscardQueuedText() = runTest {
        val store = MapPreferenceStore()
        val offline = FeedbackTransport { FeedbackTransportResult.TransientFailure("offline") }
        fun using(transport: FeedbackTransport) = FeedbackSession(
            storage = store,
            transport = transport,
            diagnostics = testCollector(),
        )
        assertEquals(FeedbackSubmitResult.QueuedOffline, using(offline).submit(draft))
        val disabled = using(DisabledFeedbackTransport)
        assertTrue(!disabled.enabled)
        assertEquals(FeedbackSubmitResult.Rejected, disabled.submit(draft))
        assertEquals(0, disabled.flushPending())
        assertEquals(1, using(FeedbackTransport { FeedbackTransportResult.Delivered(1) }).flushPending())
    }

    @Test
    fun failedQueueWriteDoesNotPromiseDelivery() = runTest {
        val store = object : com.stillswarm.base.storage.PreferenceStore by MapPreferenceStore() {
            override suspend fun <T : Any> set(key: com.stillswarm.base.storage.PreferenceKey<T>, value: T) {
                throw java.io.IOException("full")
            }
        }
        val session = FeedbackSession(
            storage = store,
            transport = FeedbackTransport { FeedbackTransportResult.TransientFailure("offline") },
            diagnostics = testCollector(),
        )
        assertEquals(FeedbackSubmitResult.Rejected, session.submitReport(draft, true).result)
        assertEquals(0, session.state.value.pendingCount)
    }

    @Test
    fun unchangedReportAfterRecreationKeepsOneQueuedCopy() = runTest {
        val transport = ImageTransport()
        val session = session(transport)
        transport.result = FeedbackTransportResult.TransientFailure("offline")
        repeat(2) {
            session.submitReport(
                draft = draft,
                requestScreenshot = it == 0,
                reportId = "same-report",
            )
        }
        assertEquals(1, session.state.value.pendingCount)
        transport.result = FeedbackTransportResult.Delivered(5)
        assertEquals(1, session.flushPending())
        assertEquals(setOf("same-report"), transport.sent.map { it.idempotencyKey }.toSet())
        assertEquals(0, transport.uploads)
    }

    private val shot = FeedbackScreenshot(byteArrayOf(1))

    private class ImageTransport : ScreenshotFeedbackTransport {
        var uploads = 0
        var requests = 0
        var action: suspend () -> ScreenshotOutcome = { ScreenshotOutcome.Omitted }
        val sent = mutableListOf<FeedbackPayload>()
        var result: FeedbackTransportResult = FeedbackTransportResult.Delivered(5)
        override suspend fun screenshotsAvailable() = true
        override suspend fun send(payload: FeedbackPayload): FeedbackTransportResult {
            sent.add(payload)
            return result
        }

        override suspend fun requestUpload(payload: FeedbackPayload): FeedbackResponse {
            requests++
            return FeedbackResponse(send(payload)) {
                uploads++
                action()
            }
        }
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
