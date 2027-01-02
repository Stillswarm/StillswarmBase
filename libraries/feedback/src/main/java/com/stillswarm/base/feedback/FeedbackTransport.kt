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

/** Intentionally disabled. Never acknowledge or discard feedback when the relay URL is missing. */
object DisabledFeedbackTransport : FeedbackTransport {
    override suspend fun send(payload: FeedbackPayload) = FeedbackTransportResult.TransientFailure("disabled")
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

/** Optional transport capability. Attachments stay in memory and are never queued. */
interface ScreenshotFeedbackTransport : FeedbackTransport {
    suspend fun screenshotsAvailable(): Boolean

    /** Sends the JSON report exactly as [FeedbackTransport.send] does, requesting optional upload permission. */
    suspend fun requestUpload(payload: FeedbackPayload): FeedbackResponse
}

fun interface ScreenshotUpload {
    suspend fun send(jpeg: ByteArray): ScreenshotOutcome
}

class FeedbackResponse(val result: FeedbackTransportResult, val upload: ScreenshotUpload? = null)

private const val HTTP_CREATED = 201
private const val IMAGE_TIMEOUT_MS = 5_000
private const val HTTP_NO_CONTENT = 204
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
) : ScreenshotFeedbackTransport {
    private val endpoint = relayBaseUrl.trimEnd('/') + "/v1/feedback"
    private val json = Json { ignoreUnknownKeys = true }

    init {
        require(endpoint.startsWith("https://") || isLocal(endpoint)) { "relayBaseUrl must use https" }
    }

    override suspend fun screenshotsAvailable(): Boolean {
        if (attestation == null || clientIdProvider == null || !endpoint.startsWith("https://")) return false
        return withContext(Dispatchers.IO) {
            try {
                val connection = URL("$endpoint/screenshots").openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.responseCode == HTTP_NO_CONTENT
                } finally {
                    connection.disconnect()
                }
            } catch (_: IOException) {
                false
            }
        }
    }

    override suspend fun send(payload: FeedbackPayload): FeedbackTransportResult = deliver(payload, false).result

    override suspend fun requestUpload(payload: FeedbackPayload): FeedbackResponse = deliver(payload, true)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun deliver(payload: FeedbackPayload, requestImage: Boolean): FeedbackResponse {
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
                resolved ?: return FeedbackResponse(FeedbackTransportResult.TransientFailure("attestation_unavailable"))
            }
        val clientId =
            try {
                clientIdProvider?.invoke()?.takeIf { it.isNotBlank() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        val headers = buildMap {
            put("Idempotency-Key", payload.idempotencyKey)
            if (token != null) put("X-Firebase-AppCheck", token)
            if (clientId != null) put("X-Feedback-Client-Id", clientId)
        }
        val ask = requestImage && token != null && clientId != null && endpoint.startsWith("https://")
        val body = FeedbackWireJson.encodePayload(payload).toByteArray(Charsets.UTF_8)
        return withContext(Dispatchers.IO) {
            val connection = URL(endpoint).openConnection() as HttpURLConnection
            try {
                if (ask) connection.setRequestProperty("X-Feedback-Screenshot", "v2")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.writeRequest(body, headers)
                val code = connection.responseCode
                val reply = readBody(connection)
                val grant = if (ask && code == HTTP_CREATED) parseGrant(reply) else null
                val upload = grant?.let {
                    ScreenshotUpload { jpeg -> uploadImage(jpeg, headers + ("X-Screenshot-Grant" to it)) }
                }
                FeedbackResponse(classify(code, reply), upload)
            } catch (io: IOException) {
                FeedbackResponse(FeedbackTransportResult.TransientFailure(io.javaClass.simpleName))
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun parseGrant(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["screenshotGrant"]?.jsonPrimitive?.content
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,2048}")) }
    }.getOrNull()

    private fun HttpURLConnection.writeRequest(body: ByteArray, headers: Map<String, String>) {
        requestMethod = "POST"
        val timeout = if ("X-Screenshot-Grant" in headers) IMAGE_TIMEOUT_MS else TIMEOUT_MS
        connectTimeout = timeout
        readTimeout = timeout
        doOutput = true
        instanceFollowRedirects = false
        setFixedLengthStreamingMode(body.size)
        headers.forEach { (name, value) -> setRequestProperty(name, value) }
        outputStream.use { it.write(body) }
    }

    private suspend fun uploadImage(jpeg: ByteArray, headers: Map<String, String>): ScreenshotOutcome =
        withContext(Dispatchers.IO) {
            val connection = URL("$endpoint/screenshots").openConnection() as HttpURLConnection
            try {
                connection.setRequestProperty("Content-Type", "image/jpeg")
                connection.writeRequest(jpeg, headers)
                if (connection.responseCode == HTTP_CREATED) ScreenshotOutcome.Stored else ScreenshotOutcome.Omitted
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
