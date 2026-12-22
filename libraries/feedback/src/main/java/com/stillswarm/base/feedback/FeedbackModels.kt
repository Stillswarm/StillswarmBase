package com.stillswarm.base.feedback

/** What the user is reporting. Wire names (`bug`, `feature`, `ux`) are part of the relay contract. */
enum class FeedbackCategory(internal val wireName: String) {
    Bug("bug"),
    Feature("feature"),
    Ux("ux"),
    ;

    internal companion object {
        fun fromWireName(raw: String): FeedbackCategory? = entries.firstOrNull { it.wireName == raw }
    }
}

/** Coarse hardware class; never a unique identifier. */
enum class DeviceTier(internal val wireName: String) {
    Low("low"),
    Mid("mid"),
    High("high"),
}

enum class FeedbackValidationIssue { MessageTooShort, MessageTooLong, ContactTooLong }

/** What the user typed in the feedback form. */
data class FeedbackDraft(
    val category: FeedbackCategory,
    val message: String,
    val contact: String? = null,
) {
    fun validate(): List<FeedbackValidationIssue> =
        buildList {
            val trimmed = message.trim()
            if (trimmed.length < MIN_MESSAGE_LENGTH) add(FeedbackValidationIssue.MessageTooShort)
            if (trimmed.length > MAX_MESSAGE_LENGTH) add(FeedbackValidationIssue.MessageTooLong)
            if ((contact?.trim()?.length ?: 0) > MAX_CONTACT_LENGTH) add(FeedbackValidationIssue.ContactTooLong)
        }

    companion object {
        const val MIN_MESSAGE_LENGTH = 10
        const val MAX_MESSAGE_LENGTH = 2000
        const val MAX_CONTACT_LENGTH = 120
    }
}

/** Auto-attached, non-PII context. Field names are part of the relay contract. */
data class FeedbackDiagnostics(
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

/** Versioned request body POSTed to the relay. */
data class FeedbackPayload(
    val schemaVersion: Int = SCHEMA_VERSION,
    val idempotencyKey: String,
    val createdAtEpochMillis: Long,
    val category: FeedbackCategory,
    val message: String,
    val contact: String? = null,
    val diagnostics: FeedbackDiagnostics,
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

sealed interface FeedbackSubmitResult {
    data class Sent(val issueNumber: Int?) : FeedbackSubmitResult

    data object QueuedOffline : FeedbackSubmitResult

    data class InvalidDraft(val issues: List<FeedbackValidationIssue>) : FeedbackSubmitResult

    data object Rejected : FeedbackSubmitResult
}

data class FeedbackQueueState(val pendingCount: Int = 0)
