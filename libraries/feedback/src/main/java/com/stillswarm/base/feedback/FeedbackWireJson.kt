package com.stillswarm.base.feedback

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
private data class WireDiagnostics(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    val sdkInt: Int,
    val deviceTier: String,
    val deviceModel: String,
    val ramClassMb: Int,
    val localeTag: String,
    val currentRoute: String,
    val entitlementStatus: String,
    val configFlags: Map<String, String>,
    val breadcrumbs: List<String>,
)

@Serializable
private data class WirePayload(
    val schemaVersion: Int,
    val idempotencyKey: String,
    val createdAtEpochMillis: Long,
    val category: String,
    val message: String,
    val contact: String? = null,
    val diagnostics: WireDiagnostics,
)

internal object FeedbackWireJson {
    private val encodeJson = Json {
        encodeDefaults = true
        explicitNulls = false
    }
    private val decodeJson = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(WirePayload.serializer())

    fun encodePayload(payload: FeedbackPayload): String =
        encodeJson.encodeToString(WirePayload.serializer(), payload.toWire())

    fun encodeQueue(queue: List<FeedbackPayload>): String =
        encodeJson.encodeToString(listSerializer, queue.map(FeedbackPayload::toWire))

    fun decodeQueue(raw: String): List<FeedbackPayload> =
        runCatching {
            decodeJson.decodeFromString(listSerializer, raw).mapNotNull(WirePayload::toDomainOrNull)
        }.getOrDefault(emptyList())
}

private fun FeedbackPayload.toWire(): WirePayload =
    WirePayload(
        schemaVersion = schemaVersion,
        idempotencyKey = idempotencyKey,
        createdAtEpochMillis = createdAtEpochMillis,
        category = category.wireName,
        message = message,
        contact = contact,
        diagnostics =
            WireDiagnostics(
                applicationId = diagnostics.applicationId,
                versionName = diagnostics.versionName,
                versionCode = diagnostics.versionCode,
                sdkInt = diagnostics.sdkInt,
                deviceTier = diagnostics.deviceTier,
                deviceModel = diagnostics.deviceModel,
                ramClassMb = diagnostics.ramClassMb,
                localeTag = diagnostics.localeTag,
                currentRoute = diagnostics.currentRoute,
                entitlementStatus = diagnostics.entitlementStatus,
                configFlags = diagnostics.configFlags,
                breadcrumbs = diagnostics.breadcrumbs,
            ),
    )

private fun WirePayload.toDomainOrNull(): FeedbackPayload? {
    val resolvedCategory = FeedbackCategory.fromWireName(category) ?: return null
    return FeedbackPayload(
        schemaVersion = schemaVersion,
        idempotencyKey = idempotencyKey,
        createdAtEpochMillis = createdAtEpochMillis,
        category = resolvedCategory,
        message = message,
        contact = contact,
        diagnostics =
            FeedbackDiagnostics(
                applicationId = diagnostics.applicationId,
                versionName = diagnostics.versionName,
                versionCode = diagnostics.versionCode,
                sdkInt = diagnostics.sdkInt,
                deviceTier = diagnostics.deviceTier,
                deviceModel = diagnostics.deviceModel,
                ramClassMb = diagnostics.ramClassMb,
                localeTag = diagnostics.localeTag,
                currentRoute = diagnostics.currentRoute,
                entitlementStatus = diagnostics.entitlementStatus,
                configFlags = diagnostics.configFlags,
                breadcrumbs = diagnostics.breadcrumbs,
            ),
    )
}
