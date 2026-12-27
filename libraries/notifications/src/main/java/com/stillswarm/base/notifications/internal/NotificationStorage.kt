package com.stillswarm.base.notifications.internal

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.stillswarm.base.notifications.AlarmPrecision
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.NotificationWeekday
import com.stillswarm.base.notifications.ScheduledNotification
import com.stillswarm.base.storage.DataStorePreferenceStore
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val DEFAULT_NOTIFICATIONS_DATASTORE_NAME = "stillswarm_notifications"

private val Context.notificationsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DEFAULT_NOTIFICATIONS_DATASTORE_NAME,
)

internal fun defaultNotificationPreferenceStore(context: Context): PreferenceStore =
    DataStorePreferenceStore(context.applicationContext.notificationsDataStore)

@Serializable
internal data class StoredNotificationRecord(
    val id: String,
    val content: StoredNotificationContent,
    val trigger: StoredTrigger,
    val nextTriggerAtMillis: Long? = null,
)

@Serializable
internal data class StoredNotificationContent(
    val channelId: String,
    val title: String,
    val body: String,
    val deepLinkUri: String? = null,
    val notificationId: Int? = null,
    val autoCancel: Boolean = true,
    val smallIconResId: Int? = null,
)

@Serializable
internal data class StoredTrigger(
    val type: String,
    val triggerAtMillis: Long? = null,
    val precision: String = AlarmPrecision.INEXACT.name,
    val flexible: Boolean = false,
    val missedGraceWindowMillis: Long = NotificationTrigger.DEFAULT_MISSED_GRACE_WINDOW_MILLIS,
    val hour: Int? = null,
    val minute: Int? = null,
    val daysOfWeek: List<String> = emptyList(),
    val intervalMinutes: Long? = null,
    val initialDelayMinutes: Long? = null,
)

internal fun StoredNotificationRecord.toDomain(): ScheduledNotification? {
    val domainTrigger = trigger.toDomain() ?: return null
    return runCatching {
        ScheduledNotification(
            id = id,
            content = NotificationContent(
                channelId = content.channelId,
                title = content.title,
                body = content.body,
                deepLinkUri = content.deepLinkUri,
                notificationId = content.notificationId,
                autoCancel = content.autoCancel,
                smallIconResId = content.smallIconResId,
            ),
            trigger = domainTrigger,
        )
    }.getOrNull()
}

internal fun ScheduledNotification.toStored(nextTriggerAtMillis: Long?): StoredNotificationRecord =
    StoredNotificationRecord(
        id = id,
        content = StoredNotificationContent(
            channelId = content.channelId,
            title = content.title,
            body = content.body,
            deepLinkUri = content.deepLinkUri,
            notificationId = content.notificationId,
            autoCancel = content.autoCancel,
            smallIconResId = content.smallIconResId,
        ),
        trigger = trigger.toStored(),
        nextTriggerAtMillis = nextTriggerAtMillis,
    )

private fun NotificationTrigger.toStored(): StoredTrigger =
    when (this) {
        is NotificationTrigger.AtTime -> StoredTrigger(
            type = TYPE_AT_TIME,
            triggerAtMillis = triggerAtMillis,
            precision = precision.name,
            flexible = flexible,
            missedGraceWindowMillis = missedGraceWindowMillis,
        )

        is NotificationTrigger.WallClock -> StoredTrigger(
            type = TYPE_WALL_CLOCK,
            precision = precision.name,
            hour = hour,
            minute = minute,
            daysOfWeek = daysOfWeek.map { it.name },
        )

        is NotificationTrigger.Periodic -> StoredTrigger(
            type = TYPE_PERIODIC,
            intervalMinutes = intervalMinutes,
            initialDelayMinutes = initialDelayMinutes,
        )
    }

private fun StoredTrigger.toDomain(): NotificationTrigger? {
    return when (type) {
        TYPE_AT_TIME -> {
            val at = triggerAtMillis ?: return null
            NotificationTrigger.AtTime(
                triggerAtMillis = at,
                precision = precision.toAlarmPrecision(),
                flexible = flexible,
                missedGraceWindowMillis = missedGraceWindowMillis,
            )
        }

        TYPE_WALL_CLOCK -> {
            val h = hour ?: return null
            val m = minute ?: return null
            val days = daysOfWeek
                .mapNotNull { name -> NotificationWeekday.entries.firstOrNull { it.name == name } }
                .toSet()
            if (days.isEmpty()) return null
            NotificationTrigger.WallClock(
                hour = h,
                minute = m,
                daysOfWeek = days,
                precision = precision.toAlarmPrecision(),
            )
        }

        TYPE_PERIODIC -> {
            val interval = intervalMinutes ?: return null
            NotificationTrigger.Periodic(
                intervalMinutes = interval,
                initialDelayMinutes = initialDelayMinutes ?: interval,
            )
        }

        else -> null
    }
}

private fun String.toAlarmPrecision(): AlarmPrecision =
    AlarmPrecision.entries.firstOrNull { it.name == this } ?: AlarmPrecision.INEXACT

private const val TYPE_AT_TIME = "at_time"
private const val TYPE_WALL_CLOCK = "wall_clock"
private const val TYPE_PERIODIC = "periodic"

internal class NotificationStorage(
    private val store: PreferenceStore,
    namespace: String = DEFAULT_NOTIFICATIONS_DATASTORE_NAME,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val entriesKey = PreferenceKey.string(
        name = "$namespace.scheduled_entries",
        defaultValue = "[]",
    )

    fun observeRecords(): Flow<List<StoredNotificationRecord>> =
        store.observe(entriesKey).map { raw -> decode(raw) }

    suspend fun getAll(): List<StoredNotificationRecord> =
        decode(store.get(entriesKey))

    suspend fun getById(id: String): StoredNotificationRecord? =
        getAll().firstOrNull { it.id == id }

    suspend fun upsert(record: StoredNotificationRecord) {
        store.update(entriesKey) { raw ->
            val current = decode(raw).filterNot { it.id == record.id }
            json.encodeToString(current + record)
        }
    }

    suspend fun updateNextTrigger(
        id: String,
        nextTriggerAtMillis: Long?,
    ) {
        store.update(entriesKey) { raw ->
            val updated = decode(raw).map { existing ->
                if (existing.id == id) existing.copy(nextTriggerAtMillis = nextTriggerAtMillis) else existing
            }
            json.encodeToString(updated)
        }
    }

    suspend fun remove(id: String) {
        store.update(entriesKey) { raw ->
            val remaining = decode(raw).filterNot { it.id == id }
            json.encodeToString(remaining)
        }
    }

    suspend fun clear() {
        store.set(entriesKey, "[]")
    }

    private fun decode(raw: String): List<StoredNotificationRecord> =
        runCatching {
            json.decodeFromString<List<StoredNotificationRecord>>(raw)
        }.getOrDefault(emptyList())
}
