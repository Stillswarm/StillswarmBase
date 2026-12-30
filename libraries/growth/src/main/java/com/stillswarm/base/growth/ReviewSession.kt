package com.stillswarm.base.growth

import com.stillswarm.base.config.ConfigKey
import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.config.ConfigSnapshot
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Optional Remote Config keys tuning [ReviewSession] eligibility thresholds. */
object ReviewConfigKeys {
    val promptEnabled: ConfigKey<Boolean> = ConfigKey.boolean(
        name = "review_prompt_enabled",
        defaultValue = true,
    )
    val minPositiveActions: ConfigKey<Int> = ConfigKey.int(
        name = "review_min_positive_actions",
        defaultValue = 5,
        validate = { it in 1..1_000 },
    )
    val minDistinctDays: ConfigKey<Int> = ConfigKey.int(
        name = "review_min_distinct_days",
        defaultValue = 3,
        validate = { it in 1..365 },
    )
    val cooldownDays: ConfigKey<Int> = ConfigKey.int(
        name = "review_cooldown_days",
        defaultValue = 90,
        validate = { it in 1..3_650 },
    )
    val frictionSuppressionDays: ConfigKey<Int> = ConfigKey.int(
        name = "review_friction_suppression_days",
        defaultValue = 14,
        validate = { it in 0..365 },
    )
    val maxPromptsPerYear: ConfigKey<Int> = ConfigKey.int(
        name = "review_max_prompts_per_year",
        defaultValue = 3,
        validate = { it in 1..20 },
    )

    val all: List<ConfigKey<*>> = listOf(
        promptEnabled,
        minPositiveActions,
        minDistinctDays,
        cooldownDays,
        frictionSuppressionDays,
        maxPromptsPerYear,
    )
}

/** Resolved policy values used to evaluate Play In-App Review eligibility. */
data class ReviewPolicy(
    val enabled: Boolean = true,
    val minPositiveActions: Int = 5,
    val minDistinctDays: Int = 3,
    val cooldownDays: Int = 90,
    val frictionSuppressionDays: Int = 14,
    val maxPromptsPerYear: Int = 3,
)

/** Observable state emitted by [ReviewSession]. */
data class ReviewSessionState(
    val positiveActions: Int = 0,
    val distinctActiveDays: Int = 0,
    val promptsInLastYear: Int = 0,
    val shouldRequestReview: Boolean = false,
    val pendingFeedbackNudge: Boolean = false,
    val loaded: Boolean = false,
)

/**
 * Play-policy-compliant behavioral gate for Google Play In-App Review and decoupled error-time
 * feedback nudges.
 *
 * Never ask opinion questions ("Enjoying the app?") before invoking [ReviewLauncher.launchReview].
 * Instead, apps report neutral lifecycle signals via [recordPositiveAction], [recordFriction],
 * and [recordFeedbackOpened].
 */
class ReviewSession(
    private val storage: PreferenceStore,
    private val configSession: ConfigSession? = null,
    private val defaultPolicy: ReviewPolicy = ReviewPolicy(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
    namespace: String = DEFAULT_NAMESPACE,
) {
    private val actionsKey = PreferenceKey.int(
        name = "growth.$namespace.positive_actions",
        defaultValue = 0,
    )
    private val activeDaysKey = PreferenceKey.stringSet(
        name = "growth.$namespace.active_days",
        defaultValue = emptySet(),
    )
    private val historyKey = PreferenceKey.string(
        name = "growth.$namespace.prompt_history_ms",
        defaultValue = "",
    )
    private val lastFrictionKey = PreferenceKey.long(
        name = "growth.$namespace.last_friction_ms",
        defaultValue = 0L,
    )

    private val mutex = Mutex()
    private var feedbackNudgeShownThisSession = false

    private val mutableState = MutableStateFlow(ReviewSessionState())
    val state: StateFlow<ReviewSessionState> = mutableState.asStateFlow()

    init {
        require(namespace.matches(NAMESPACE_PATTERN)) { "Invalid growth namespace: $namespace" }
    }

    /**
     * Loads persisted counters and evaluates initial eligibility. When a [configSession] is
     * attached, collects [ConfigSession.state] until the caller's coroutine scope is cancelled;
     * launch once in an application-owned scope.
     */
    suspend fun start() {
        val config = configSession
        if (config == null) {
            mutex.withLock {
                refreshStateLocked(
                    nowMillis = clockMillis(),
                    policy = defaultPolicy,
                    pendingFeedbackNudge = mutableState.value.pendingFeedbackNudge,
                )
            }
            return
        }
        config.state.collect { configState ->
            mutex.withLock {
                refreshStateLocked(
                    nowMillis = clockMillis(),
                    policy = resolvePolicy(configState.snapshot),
                    pendingFeedbackNudge = mutableState.value.pendingFeedbackNudge,
                )
            }
        }
    }

    /** Records a completed positive user action and updates [ReviewSessionState.shouldRequestReview]. */
    suspend fun recordPositiveAction() {
        mutex.withLock {
            val now = clockMillis()
            val policy = resolvePolicy()
            val todayEpochDay = now / MILLIS_PER_DAY

            storage.edit {
                val updatedActions = get(actionsKey) + 1
                val updatedDays = (get(activeDaysKey) + todayEpochDay.toString())
                    .mapNotNull { it.toLongOrNull() }
                    .sorted()
                    .takeLast(MAX_TRACKED_ACTIVE_DAYS)
                    .map { it.toString() }
                    .toSet()
                set(actionsKey, updatedActions)
                set(activeDaysKey, updatedDays)
            }

            refreshStateLocked(
                nowMillis = now,
                policy = policy,
                pendingFeedbackNudge = mutableState.value.pendingFeedbackNudge,
            )
        }
    }

    /**
     * Records a user-visible error or frustrating event. Always refreshes the friction suppression
     * window (suppressing In-App Review for [ReviewPolicy.frictionSuppressionDays]). When
     * [offerFeedbackPrompt] is true, sets [ReviewSessionState.pendingFeedbackNudge] at most once
     * per app session.
     */
    suspend fun recordFriction(offerFeedbackPrompt: Boolean = true) {
        mutex.withLock {
            val now = clockMillis()
            storage.edit {
                set(lastFrictionKey, now)
            }

            val shouldShowNudge = offerFeedbackPrompt && !feedbackNudgeShownThisSession
            if (shouldShowNudge) {
                feedbackNudgeShownThisSession = true
            }

            refreshStateLocked(
                nowMillis = now,
                policy = resolvePolicy(),
                pendingFeedbackNudge = mutableState.value.pendingFeedbackNudge || shouldShowNudge,
                forceSuppressReview = true,
            )
        }
    }

    /**
     * Records that the user opened the Feedback sheet. Starts the friction suppression window so
     * In-App Review won't fire shortly after a bug report, and clears any pending feedback nudge.
     */
    suspend fun recordFeedbackOpened() {
        mutex.withLock {
            val now = clockMillis()
            storage.edit {
                set(lastFrictionKey, now)
            }
            refreshStateLocked(
                nowMillis = now,
                policy = resolvePolicy(),
                pendingFeedbackNudge = false,
                forceSuppressReview = true,
            )
        }
    }

    /**
     * Atomically consumes a pending review trigger and persists the attempt timestamp BEFORE
     * calling [ReviewLauncher.launchReview], preventing duplicate launches or loops under Play
     * quota suppression. Returns `true` if the caller should launch the review flow now.
     */
    suspend fun consumeReviewTrigger(): Boolean = mutex.withLock {
        val current = mutableState.value
        if (!current.loaded || !current.shouldRequestReview) return@withLock false

        val now = clockMillis()
        var updatedHistorySize = 0
        storage.edit {
            val updatedHistory = (parseTimestamps(get(historyKey)) + now)
                .filter { (now - it) < MILLIS_PER_YEAR }
                .sorted()
            updatedHistorySize = updatedHistory.size
            set(historyKey, encodeTimestamps(updatedHistory))
        }
        mutableState.update {
            it.copy(
                promptsInLastYear = updatedHistorySize,
                shouldRequestReview = false,
            )
        }
        true
    }

    /** Clears [ReviewSessionState.pendingFeedbackNudge] after the host displays or dismisses it. */
    fun dismissFeedbackNudge() {
        mutableState.update { it.copy(pendingFeedbackNudge = false) }
    }

    private suspend fun refreshStateLocked(
        nowMillis: Long,
        policy: ReviewPolicy,
        pendingFeedbackNudge: Boolean,
        forceSuppressReview: Boolean = false,
    ) {
        val positiveActions = storage.get(actionsKey)
        val distinctDays = storage.get(activeDaysKey).size
        val history = parseTimestamps(storage.get(historyKey))
            .filter { (nowMillis - it) < MILLIS_PER_YEAR }
        val lastFrictionMs = storage.get(lastFrictionKey)

        val eligible =
            !forceSuppressReview &&
                isEligible(
                    positiveActions = positiveActions,
                    distinctDays = distinctDays,
                    recentPrompts = history,
                    lastFrictionMs = lastFrictionMs,
                    nowMillis = nowMillis,
                    policy = policy,
                )

        mutableState.value = ReviewSessionState(
            positiveActions = positiveActions,
            distinctActiveDays = distinctDays,
            promptsInLastYear = history.size,
            shouldRequestReview = eligible,
            pendingFeedbackNudge = pendingFeedbackNudge,
            loaded = true,
        )
    }

    private fun isEligible(
        positiveActions: Int,
        distinctDays: Int,
        recentPrompts: List<Long>,
        lastFrictionMs: Long,
        nowMillis: Long,
        policy: ReviewPolicy,
    ): Boolean {
        if (!policy.enabled) return false
        if (positiveActions < policy.minPositiveActions) return false
        if (distinctDays < policy.minDistinctDays) return false

        val frictionWindowMs = policy.frictionSuppressionDays * MILLIS_PER_DAY
        if (lastFrictionMs > 0L && (nowMillis - lastFrictionMs) < frictionWindowMs) {
            return false
        }

        if (recentPrompts.size >= policy.maxPromptsPerYear) return false

        val lastPromptMs = recentPrompts.maxOrNull() ?: 0L
        val cooldownMs = policy.cooldownDays * MILLIS_PER_DAY
        if (lastPromptMs > 0L && (nowMillis - lastPromptMs) < cooldownMs) {
            return false
        }

        return true
    }

    private fun resolvePolicy(snapshot: ConfigSnapshot? = configSession?.state?.value?.snapshot): ReviewPolicy {
        if (snapshot == null) return defaultPolicy
        return ReviewPolicy(
            enabled = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.promptEnabled,
                fallback = defaultPolicy.enabled,
            ),
            minPositiveActions = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.minPositiveActions,
                fallback = defaultPolicy.minPositiveActions,
            ),
            minDistinctDays = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.minDistinctDays,
                fallback = defaultPolicy.minDistinctDays,
            ),
            cooldownDays = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.cooldownDays,
                fallback = defaultPolicy.cooldownDays,
            ),
            frictionSuppressionDays = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.frictionSuppressionDays,
                fallback = defaultPolicy.frictionSuppressionDays,
            ),
            maxPromptsPerYear = safeGet(
                snapshot = snapshot,
                key = ReviewConfigKeys.maxPromptsPerYear,
                fallback = defaultPolicy.maxPromptsPerYear,
            ),
        )
    }

    private fun <T : Any> safeGet(
        snapshot: ConfigSnapshot,
        key: ConfigKey<T>,
        fallback: T,
    ): T = try {
        snapshot.get(key)
    } catch (_: IllegalArgumentException) {
        fallback
    }

    private fun parseTimestamps(raw: String): List<Long> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }
    }

    private fun encodeTimestamps(timestamps: List<Long>): String =
        timestamps.joinToString(separator = ",")

    companion object {
        const val DEFAULT_NAMESPACE = "app"
        private const val MAX_TRACKED_ACTIVE_DAYS = 365
        private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1_000L
        private const val MILLIS_PER_YEAR = 365L * MILLIS_PER_DAY
        private val NAMESPACE_PATTERN = Regex("[A-Za-z][A-Za-z0-9_.-]*")
    }
}
