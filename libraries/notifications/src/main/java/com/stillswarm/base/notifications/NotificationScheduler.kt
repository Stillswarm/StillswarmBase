package com.stillswarm.base.notifications

import kotlinx.coroutines.flow.Flow

/**
 * Vendor-free contract for posting and scheduling local notifications.
 *
 * ViewModels and repositories depend on this interface so tests can substitute
 * `FakeNotificationScheduler` from `:testing`.
 */
interface NotificationScheduler {
    fun registerChannels(channels: List<NotificationChannelSpec>)

    fun hasPermission(): Boolean

    fun isChannelEnabled(channelId: String): Boolean

    fun canScheduleExactAlarms(): Boolean

    fun postNow(
        id: String,
        content: NotificationContent,
    ): Boolean

    suspend fun schedule(notification: ScheduledNotification): ScheduleResult

    suspend fun cancel(id: String)

    suspend fun cancelAll()

    fun observeScheduled(): Flow<List<ScheduledNotification>>

    suspend fun rescheduleAll()
}
