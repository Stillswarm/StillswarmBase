package com.stillswarm.base.feedback

import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Supplies an attestation token (for example Firebase App Check) or null when temporarily unavailable. */
fun interface AttestationTokenProvider {
    suspend fun token(): String?
}

sealed interface FeedbackTransportResult {
    data class Delivered(val issueNumber: Int?) : FeedbackTransportResult

    data class TransientFailure(val reason: String) : FeedbackTransportResult

    data class PermanentFailure(val reason: String) : FeedbackTransportResult
}

fun interface FeedbackTransport {
    suspend fun send(payload: FeedbackPayload): FeedbackTransportResult
}

/**
 * Returns a persistent, non-PII random UUID stored in [storage] for secondary per-install rate limiting
 * via `X-Feedback-Client-Id` (never included in GitHub Issues).
 */
fun preferenceFeedbackClientIdProvider(
    storage: PreferenceStore,
    namespace: String = "default",
): suspend () -> String {
    val key = PreferenceKey.string(name = "feedback.$namespace.client_id", defaultValue = "")
    return {
        val existing = storage.get(key)
        existing.ifBlank { UUID.randomUUID().toString().also { storage.set(key, it) } }
    }
}

private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299
private const val HTTP_REQUEST_TIMEOUT = 408
private const val HTTP_TOO_MANY = 429
private const val HTTP_SERVER_ERROR_MIN = 500
private const val TIMEOUT_MS = 15_000

/**
 * POSTs payloads as JSON to `<relayBaseUrl>/v1/feedback`. HTTPS only (cleartext allowed for localhost).
 *
 * When [attestation] is non-null, a missing/failed attestation token short-circuits as [FeedbackTransportResult.TransientFailure]
 * without hitting the network so offline or cold-resume reports stay safely queued instead of receiving HTTP 401.
 */
class HttpUrlConnectionFeedbackTransport(
    relayBaseUrl: String,
    private val attestation: AttestationTokenProvider? = null,
    private val clientIdProvider: (suspend () -> String?)? = null,
) : FeedbackTransport {
    private val endpoint = relayBaseUrl.trimEnd('/') + "/v1/feedback"
    private val json = Json { ignoreUnknownKeys = true }

    init {
        require(endpoint.startsWith("https://") || isLocal(endpoint)) { "relayBaseUrl must use https" }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun send(payload: FeedbackPayload): FeedbackTransportResult {
        val token =
            if (attestation == null) {
                null
            } else {
                val resolved =
                    try {
                        attestation.token()?.takeIf { it.isNotBlank() }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        null
                    }
                resolved ?: return FeedbackTransportResult.TransientFailure("attestation_unavailable")
            }
        val clientId =
            try {
                clientIdProvider?.invoke()?.takeIf { it.isNotBlank() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        val body = FeedbackWireJson.encodePayload(payload)
        return withContext(Dispatchers.IO) {
            post(
                body = body,
                idempotencyKey = payload.idempotencyKey,
                token = token,
                clientId = clientId,
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun post(
        body: String,
        idempotencyKey: String,
        token: String?,
        clientId: String?,
    ): FeedbackTransportResult {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Idempotency-Key", idempotencyKey)
            if (token != null) connection.setRequestProperty("X-Firebase-AppCheck", token)
            if (clientId != null) connection.setRequestProperty("X-Feedback-Client-Id", clientId)
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            classify(connection.responseCode, readBody(connection))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (io: IOException) {
            FeedbackTransportResult.TransientFailure(io.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBody(connection: HttpURLConnection): String =
        try {
            val stream = if (connection.responseCode in HTTP_OK_MIN..HTTP_OK_MAX) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } catch (_: IOException) {
            ""
        }

    private fun classify(
        code: Int,
        body: String,
    ): FeedbackTransportResult =
        when {
            code in HTTP_OK_MIN..HTTP_OK_MAX -> FeedbackTransportResult.Delivered(parseIssueNumber(body))
            code == HTTP_REQUEST_TIMEOUT || code == HTTP_TOO_MANY || code >= HTTP_SERVER_ERROR_MIN ->
                FeedbackTransportResult.TransientFailure("http_$code")
            else -> FeedbackTransportResult.PermanentFailure("http_$code")
        }

    private fun parseIssueNumber(body: String): Int? =
        runCatching { json.parseToJsonElement(body).jsonObject["issueNumber"]?.jsonPrimitive?.intOrNull }.getOrNull()

    private fun isLocal(url: String) = url.startsWith("http://localhost") || url.startsWith("http://127.0.0.1")
}
