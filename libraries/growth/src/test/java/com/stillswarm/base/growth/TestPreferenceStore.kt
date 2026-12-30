package com.stillswarm.base.growth

import com.stillswarm.base.storage.PreferenceEditor
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Local in-memory [PreferenceStore] for `:libraries:growth` tests (`:testing` depends on this module). */
internal class TestPreferenceStore : PreferenceStore {
    private val mutex = Mutex()
    private val values = MutableStateFlow<Map<String, Any>>(emptyMap())

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> observe(key: PreferenceKey<T>): Flow<T> =
        values.map { (it[key.name] as? T) ?: key.defaultValue }.distinctUntilChanged()

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Any> get(key: PreferenceKey<T>): T =
        mutex.withLock { (values.value[key.name] as? T) ?: key.defaultValue }

    override suspend fun <T : Any> set(key: PreferenceKey<T>, value: T) {
        mutex.withLock { values.value = values.value + (key.name to value) }
    }

    override suspend fun <T : Any> remove(key: PreferenceKey<T>) {
        mutex.withLock { values.value = values.value - key.name }
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Any> update(key: PreferenceKey<T>, transform: (T) -> T): T =
        mutex.withLock {
            val next = transform((values.value[key.name] as? T) ?: key.defaultValue)
            values.value = values.value + (key.name to next)
            next
        }

    override suspend fun edit(block: PreferenceEditor.() -> Unit) {
        mutex.withLock {
            val draft = values.value.toMutableMap()
            val editor = object : PreferenceEditor {
                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> get(key: PreferenceKey<T>): T =
                    (draft[key.name] as? T) ?: key.defaultValue

                override fun <T : Any> set(key: PreferenceKey<T>, value: T) {
                    draft[key.name] = value
                }

                override fun <T : Any> remove(key: PreferenceKey<T>) {
                    draft.remove(key.name)
                }
            }
            editor.block()
            values.value = draft.toMap()
        }
    }
}
