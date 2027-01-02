package com.stillswarm.base.feedback

import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One ephemeral JPEG. Neither bytes nor device URIs enter the JSON wire format or retry queue. */
class FeedbackScreenshot(jpeg: ByteArray) {
    init {
        require(jpeg.size in 1..MAX_BYTES)
    }

    internal val jpeg = jpeg.copyOf()

    companion object {
        const val MAX_BYTES = 1024 * 1024
    }
}

/**
 * Orchestrates feedback submission with an offline retry queue persisted in [storage].
 * Transient failures keep the report queued; permanent failures drop it.
 */
class FeedbackSession(
    private val storage: PreferenceStore,
    private val transport: FeedbackTransport,
    private val diagnostics: FeedbackDiagnosticsCollector,
    private val namespace: String = "default",
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val queueKey = PreferenceKey.string(name = "feedback.$namespace.queue", defaultValue = "[]")
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(FeedbackQueueState())
    val state: StateFlow<FeedbackQueueState> = mutableState.asStateFlow()

    init {
        require(maxQueueSize >= 1) { "maxQueueSize must be >= 1" }
    }

    val enabled: Boolean get() = transport !== DisabledFeedbackTransport

    @Suppress("TooGenericExceptionCaught")
    suspend fun screenshotsAvailable(): Boolean = try {
        (transport as? ScreenshotFeedbackTransport)?.screenshotsAvailable() == true
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }

    suspend fun submit(draft: FeedbackDraft): FeedbackSubmitResult =
        submitReport(draft, requestScreenshot = false).result

    /** Complete text delivery before offering a single, optional image upload outside the queue lock. */
    @Suppress("TooGenericExceptionCaught")
    suspend fun submitReport(
        draft: FeedbackDraft,
        requestScreenshot: Boolean,
        reportId: String = idGenerator(),
    ): FeedbackReceipt = try {
        deliver(
            draft = draft,
            requestScreenshot = requestScreenshot,
            reportId = reportId,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        // A failed write or unavailable provider cannot be reported as a successful submission.
        FeedbackReceipt(FeedbackSubmitResult.Rejected)
    }

    private suspend fun deliver(
        draft: FeedbackDraft,
        requestScreenshot: Boolean,
        reportId: String,
    ): FeedbackReceipt {
        if (!enabled) return FeedbackReceipt(FeedbackSubmitResult.Rejected)
        val issues = draft.validate()
        if (issues.isNotEmpty()) return FeedbackReceipt(FeedbackSubmitResult.InvalidDraft(issues))
        val payload = FeedbackPayload(
            idempotencyKey = reportId,
            createdAtEpochMillis = clock(),
            category = draft.category,
            message = draft.message.trim(),
            contact = draft.contact?.trim()?.takeIf { it.isNotEmpty() },
            diagnostics = diagnostics.collect(),
        )
        return mutex.withLock {
            val response = if (requestScreenshot && draft.category == FeedbackCategory.Bug &&
                transport is ScreenshotFeedbackTransport
            ) {
                transport.requestUpload(payload)
            } else {
                FeedbackResponse(transport.send(payload))
            }
            when (val result = response.result) {
                is FeedbackTransportResult.Delivered ->
                    FeedbackReceipt(FeedbackSubmitResult.Sent(result.issueNumber), response.upload)
                is FeedbackTransportResult.PermanentFailure -> FeedbackReceipt(FeedbackSubmitResult.Rejected)
                is FeedbackTransportResult.TransientFailure -> {
                    enqueue(payload)
                    FeedbackReceipt(FeedbackSubmitResult.QueuedOffline)
                }
            }
        }
    }

    /** Retries queued reports oldest first; stops at the first transient failure. Returns delivered count. */
    suspend fun flushPending(): Int =
        mutex.withLock {
            val initial = readQueue()
            if (initial.isEmpty()) {
                mutableState.value = FeedbackQueueState(pendingCount = 0)
                return@withLock 0
            }
            var delivered = 0
            val remaining = initial.toMutableList()
            while (remaining.isNotEmpty()) {
                val next = remaining.first()
                val result = transport.send(next)
                if (result is FeedbackTransportResult.TransientFailure) break
                remaining.removeAt(0)
                if (result is FeedbackTransportResult.Delivered) delivered++
            }
            if (remaining.size != initial.size) {
                writeQueue(remaining)
            } else {
                mutableState.value = FeedbackQueueState(pendingCount = remaining.size)
            }
            delivered
        }

    private suspend fun enqueue(payload: FeedbackPayload) {
        val pending = readQueue()
        if (pending.none { it.idempotencyKey == payload.idempotencyKey }) {
            writeQueue((pending + payload).takeLast(maxQueueSize))
        }
    }

    private suspend fun readQueue(): List<FeedbackPayload> = FeedbackWireJson.decodeQueue(storage.get(queueKey))

    private suspend fun writeQueue(queue: List<FeedbackPayload>) {
        storage.set(queueKey, FeedbackWireJson.encodeQueue(queue))
        mutableState.value = FeedbackQueueState(pendingCount = queue.size)
    }

    companion object {
        const val DEFAULT_MAX_QUEUE = 10
    }
}


enum class ScreenshotOutcome { Stored, Omitted, Unconfirmed }

/** Ephemeral upload capability. No image data or grant is included in the report or queue. */
class FeedbackReceipt internal constructor(
    val result: FeedbackSubmitResult,
    private val upload: ScreenshotUpload? = null,
) {
    private val consumed = AtomicBoolean(false)

    @Suppress("TooGenericExceptionCaught")
    suspend fun attach(screenshot: FeedbackScreenshot): ScreenshotOutcome {
        if (upload == null || !consumed.compareAndSet(false, true)) return ScreenshotOutcome.Omitted
        return try {
            withTimeoutOrNull(UPLOAD_TIMEOUT_MS) { upload.send(screenshot.jpeg) } ?: ScreenshotOutcome.Unconfirmed
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ScreenshotOutcome.Unconfirmed
        }
    }

    private companion object {
        const val UPLOAD_TIMEOUT_MS = 10_000L
    }
}
