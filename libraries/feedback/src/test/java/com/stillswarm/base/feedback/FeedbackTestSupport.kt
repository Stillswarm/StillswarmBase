package com.stillswarm.base.feedback

import com.stillswarm.base.storage.PreferenceEditor
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Minimal map-backed store; `:testing` cannot be used here because it depends on this module. */
@Suppress("UNCHECKED_CAST")
internal class MapPreferenceStore : PreferenceStore {
    private val values = mutableMapOf<String, Any>()

    override fun <T : Any> observe(key: PreferenceKey<T>): Flow<T> = emptyFlow()

    override suspend fun <T : Any> get(key: PreferenceKey<T>): T = (values[key.name] as T?) ?: key.defaultValue

    override suspend fun <T : Any> set(
        key: PreferenceKey<T>,
        value: T,
    ) {
        values[key.name] = value
    }

    override suspend fun <T : Any> remove(key: PreferenceKey<T>) {
        values.remove(key.name)
    }

    override suspend fun <T : Any> update(
        key: PreferenceKey<T>,
        transform: (T) -> T,
    ): T = transform(get(key)).also { set(key, it) }

    override suspend fun edit(block: PreferenceEditor.() -> Unit) = error("unused in feedback tests")
}

internal class ScriptedTransport(private val results: MutableList<FeedbackTransportResult>) : FeedbackTransport {
    val sent = mutableListOf<FeedbackPayload>()

    override suspend fun send(payload: FeedbackPayload): FeedbackTransportResult {
        sent += payload
        return if (results.size > 1) results.removeAt(0) else results.first()
    }
}

internal fun testCollector(): FeedbackDiagnosticsCollector =
    FeedbackDiagnosticsCollector(
        metadata =
            AppBuildMetadata(
                applicationId = "com.example.app",
                versionName = "1.0",
                versionCode = 7L,
            ),
        deviceProvider = {
            FeedbackDiagnosticsCollector.DeviceInfo(
                sdkInt = 34,
                model = "Pixel",
                ramClassMb = 4096,
                isLowRamDevice = false,
            )
        },
        routeProvider = { "detail/42?token=secret" },
    )
