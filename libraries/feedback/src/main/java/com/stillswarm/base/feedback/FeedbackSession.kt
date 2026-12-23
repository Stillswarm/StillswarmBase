package com.stillswarm.base.feedback

import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

    suspend fun submit(draft: FeedbackDraft): FeedbackSubmitResult {
        val issues = draft.validate()
        if (issues.isNotEmpty()) return FeedbackSubmitResult.InvalidDraft(issues)
        val payload =
            FeedbackPayload(
                idempotencyKey = idGenerator(),
                createdAtEpochMillis = clock(),
                category = draft.category,
                message = draft.message.trim(),
                contact = draft.contact?.trim()?.takeIf { it.isNotEmpty() },
                diagnostics = diagnostics.collect(),
            )
        return mutex.withLock {
            when (val result = transport.send(payload)) {
                is FeedbackTransportResult.Delivered -> FeedbackSubmitResult.Sent(result.issueNumber)
                is FeedbackTransportResult.PermanentFailure -> FeedbackSubmitResult.Rejected
                is FeedbackTransportResult.TransientFailure -> {
                    enqueue(payload)
                    FeedbackSubmitResult.QueuedOffline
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
        writeQueue((readQueue() + payload).takeLast(maxQueueSize))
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
