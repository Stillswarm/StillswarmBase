package com.stillswarm.base.notifications

import android.content.Context
import com.stillswarm.base.notifications.internal.DEFAULT_NOTIFICATIONS_DATASTORE_NAME
import com.stillswarm.base.notifications.internal.NotificationAlarmEngine
import com.stillswarm.base.notifications.internal.NotificationPoster
import com.stillswarm.base.notifications.internal.NotificationPosterBackend
import com.stillswarm.base.notifications.internal.NotificationSchedulerCore
import com.stillswarm.base.notifications.internal.NotificationStorage
import com.stillswarm.base.notifications.internal.NotificationWorkEngine
import com.stillswarm.base.notifications.internal.defaultNotificationPreferenceStore
import com.stillswarm.base.storage.PreferenceStore

/**
 * Configuration passed once during app startup (typically in `Application.onCreate`).
 *
 * [defaultSmallIconResId] should be a monochrome drawable suitable for the Android status bar.
 */
data class AndroidNotificationConfig(
    val defaultSmallIconResId: Int,
    val namespace: String = DEFAULT_NOTIFICATIONS_DATASTORE_NAME,
    val eventListener: NotificationEventListener? = null,
)

/**
 * Process-level entry point for local notifications.
 *
 * Call [initialize] in `Application.onCreate` so reboot/alarm receivers use your app's small icon,
 * namespace, and optional telemetry listener. If a receiver wakes up before explicit initialization,
 * it falls back safely to the app's launcher icon and the default `stillswarm_notifications` store.
 */
object StillswarmNotifications {
    private val lock = Any()

    @Volatile
    private var config: AndroidNotificationConfig? = null

    @Volatile
    private var customStore: PreferenceStore? = null

    @Volatile
    private var cachedCore: NotificationSchedulerCore? = null

    fun initialize(
        context: Context,
        config: AndroidNotificationConfig,
        preferenceStore: PreferenceStore? = null,
    ): NotificationScheduler {
        synchronized(lock) {
            this.config = config
            this.customStore = preferenceStore
            val core = createCore(
                context = context.applicationContext,
                config = config,
                preferenceStore = preferenceStore,
            )
            cachedCore = core
            return core
        }
    }

    fun scheduler(context: Context): NotificationScheduler =
        internalScheduler(context)

    internal fun internalScheduler(context: Context): NotificationSchedulerCore {
        cachedCore?.let { return it }
        synchronized(lock) {
            cachedCore?.let { return it }
            val appContext = context.applicationContext
            val activeConfig = config ?: AndroidNotificationConfig(
                defaultSmallIconResId = appContext.applicationInfo.icon,
            )
            return createCore(
                context = appContext,
                config = activeConfig,
                preferenceStore = customStore,
            ).also { cachedCore = it }
        }
    }

    private fun createCore(
        context: Context,
        config: AndroidNotificationConfig,
        preferenceStore: PreferenceStore?,
    ): NotificationSchedulerCore {
        val store = preferenceStore ?: defaultNotificationPreferenceStore(context)
        val poster = NotificationPoster(
            context = context,
            defaultSmallIconResId = config.defaultSmallIconResId,
        )
        return NotificationSchedulerCore(
            storage = NotificationStorage(
                store = store,
                namespace = config.namespace,
            ),
            poster = object : NotificationPosterBackend {
                override fun registerChannels(channels: List<NotificationChannelSpec>) {
                    poster.registerChannels(channels)
                }

                override fun hasPermission(): Boolean = poster.hasPermission()

                override fun isChannelEnabled(channelId: String): Boolean =
                    poster.isChannelEnabled(channelId)

                override fun post(
                    id: String,
                    content: NotificationContent,
                ): Boolean = poster.post(id = id, content = content)
            },
            alarmBackend = NotificationAlarmEngine(context),
            workBackend = NotificationWorkEngine(context),
            eventListener = config.eventListener,
        )
    }
}
