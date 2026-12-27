package com.stillswarm.base.growth

import com.stillswarm.base.config.ConfigFetchStatus
import com.stillswarm.base.config.ConfigKey
import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.config.ConfigState
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Standard Remote Config keys for SemVer force/soft app update gating. */
object UpdateConfigKeys {
    val minSupportedVersion: ConfigKey<String> = ConfigKey.string(
        name = "min_supported_version",
        defaultValue = "",
        validate = { it.isEmpty() || SemVer.parseStrictOrNull(it) != null },
    )
    val recommendedVersion: ConfigKey<String> = ConfigKey.string(
        name = "recommended_version",
        defaultValue = "",
        validate = { it.isEmpty() || SemVer.parseStrictOrNull(it) != null },
    )

    val all: List<ConfigKey<*>> = listOf(minSupportedVersion, recommendedVersion)
}

/** Evaluated update requirement for the currently installed version. */
sealed interface UpdateRequirement {
    data object UpToDate : UpdateRequirement

    data class SoftRecommended(
        val installedVersion: SemVer,
        val targetVersion: SemVer,
    ) : UpdateRequirement

    data class ForceRequired(
        val installedVersion: SemVer,
        val targetVersion: SemVer,
    ) : UpdateRequirement
}

/** Observable state emitted by [UpdateGateSession]. */
data class UpdateGateState(
    val requirement: UpdateRequirement = UpdateRequirement.UpToDate,
    val configLoaded: Boolean = false,
    val remoteConfigSettled: Boolean = configLoaded,
)

/**
 * Evaluates Remote Config `min_supported_version` (force) and `recommended_version` (soft,
 * snoozeable) against the installed [installedVersionName].
 *
 * Force updates always take precedence over soft updates. Soft-update snoozes expire after
 * [softSnoozeDurationMillis] or immediately when Remote Config raises `recommended_version`.
 * Malformed or blank [installedVersionName] values fail open to [UpdateRequirement.UpToDate].
 */
class UpdateGateSession(
    installedVersionName: String,
    private val configSession: ConfigSession,
    private val storage: PreferenceStore,
    private val minSupportedKey: ConfigKey<String> = UpdateConfigKeys.minSupportedVersion,
    private val recommendedKey: ConfigKey<String> = UpdateConfigKeys.recommendedVersion,
    private val softSnoozeDurationMillis: Long = DEFAULT_SOFT_SNOOZE_MILLIS,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    namespace: String = DEFAULT_NAMESPACE,
) {
    private val installedVersion: SemVer? = SemVer.parseInstalledOrNull(installedVersionName)
    private val snoozedVersionKey = PreferenceKey.string(
        name = "growth.$namespace.snoozed_version",
        defaultValue = "",
    )
    private val snoozedAtKey = PreferenceKey.long(
        name = "growth.$namespace.snoozed_at_ms",
        defaultValue = 0L,
    )
    private val mutex = Mutex()
    private var snoozedVersion: SemVer? = null
    private var snoozedAtMillis: Long = 0L
    private var storageLoaded: Boolean = false

    private val mutableState = MutableStateFlow(UpdateGateState())
    val state: StateFlow<UpdateGateState> = mutableState.asStateFlow()

    init {
        require(namespace.matches(NAMESPACE_PATTERN)) { "Invalid growth namespace: $namespace" }
        require(softSnoozeDurationMillis >= 0L) { "softSnoozeDurationMillis must be non-negative" }
    }

    /**
     * Loads persisted soft-update snooze state and collects [ConfigSession.state] until the
     * caller's coroutine scope is cancelled. Launch once in an application-owned scope.
     */
    suspend fun start() {
        ensureStorageLoaded()
        configSession.state.collect { configState ->
            mutex.withLock {
                val minSupported = SemVer.parseStrictOrNull(configState.snapshot.get(minSupportedKey))
                val recommended = SemVer.parseStrictOrNull(configState.snapshot.get(recommendedKey))
                val requirement = evaluate(
                    installed = installedVersion,
                    minSupported = minSupported,
                    recommended = recommended,
                    snoozedVersion = snoozedVersion,
                    snoozedAtMillis = snoozedAtMillis,
                    nowMillis = clockMillis(),
                )
                mutableState.value = UpdateGateState(
                    requirement = requirement,
                    configLoaded = configState.localLoaded && storageLoaded,
                    remoteConfigSettled = isRemoteConfigSettled(configState),
                )
            }
        }
    }

    /** Snoozes the currently recommended soft update version for [softSnoozeDurationMillis]. */
    suspend fun snoozeSoftUpdate() {
        ensureStorageLoaded()
        mutex.withLock {
            val current = mutableState.value.requirement as? UpdateRequirement.SoftRecommended ?: return@withLock
            val now = clockMillis()
            storage.edit {
                set(snoozedVersionKey, current.targetVersion.toString())
                set(snoozedAtKey, now)
            }
            snoozedVersion = current.targetVersion
            snoozedAtMillis = now
            mutableState.update { it.copy(requirement = UpdateRequirement.UpToDate) }
        }
    }

    /** Clears any persisted soft-update snooze and re-evaluates immediately. */
    suspend fun clearSnooze() {
        ensureStorageLoaded()
        mutex.withLock {
            storage.edit {
                remove(snoozedVersionKey)
                remove(snoozedAtKey)
            }
            snoozedVersion = null
            snoozedAtMillis = 0L
            val configState = configSession.state.value
            val minSupported = SemVer.parseStrictOrNull(configState.snapshot.get(minSupportedKey))
            val recommended = SemVer.parseStrictOrNull(configState.snapshot.get(recommendedKey))
            mutableState.value = UpdateGateState(
                requirement = evaluate(
                    installed = installedVersion,
                    minSupported = minSupported,
                    recommended = recommended,
                    snoozedVersion = null,
                    snoozedAtMillis = 0L,
                    nowMillis = clockMillis(),
                ),
                configLoaded = configState.localLoaded && storageLoaded,
                remoteConfigSettled = isRemoteConfigSettled(configState),
            )
        }
    }

    private suspend fun ensureStorageLoaded() {
        mutex.withLock {
            if (storageLoaded) return@withLock
            val rawSnoozedVersion = storage.get(snoozedVersionKey)
            snoozedVersion = SemVer.parseStrictOrNull(rawSnoozedVersion)
            snoozedAtMillis = storage.get(snoozedAtKey)
            storageLoaded = true
        }
    }

    private fun isRemoteConfigSettled(configState: ConfigState): Boolean =
        configState.localLoaded &&
            storageLoaded &&
            configState.fetchStatus != ConfigFetchStatus.NotStarted &&
            configState.fetchStatus != ConfigFetchStatus.Fetching

    private fun evaluate(
        installed: SemVer?,
        minSupported: SemVer?,
        recommended: SemVer?,
        snoozedVersion: SemVer?,
        snoozedAtMillis: Long,
        nowMillis: Long,
    ): UpdateRequirement {
        if (installed == null) return UpdateRequirement.UpToDate

        if (minSupported != null && installed < minSupported) {
            val target = if (recommended != null && recommended > minSupported) recommended else minSupported
            return UpdateRequirement.ForceRequired(
                installedVersion = installed,
                targetVersion = target,
            )
        }

        if (recommended != null && installed < recommended) {
            val snoozeActive =
                snoozedVersion != null &&
                    snoozedVersion >= recommended &&
                    snoozedAtMillis > 0L &&
                    (nowMillis - snoozedAtMillis) in 0L until softSnoozeDurationMillis
            if (!snoozeActive) {
                return UpdateRequirement.SoftRecommended(
                    installedVersion = installed,
                    targetVersion = recommended,
                )
            }
        }

        return UpdateRequirement.UpToDate
    }

    companion object {
        const val DEFAULT_NAMESPACE = "app"
        const val DEFAULT_SOFT_SNOOZE_MILLIS = 7L * 24L * 60L * 60L * 1_000L
        private val NAMESPACE_PATTERN = Regex("[A-Za-z][A-Za-z0-9_.-]*")
    }
}
