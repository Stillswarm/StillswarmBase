package com.stillswarm.base.notifications.internal

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.stillswarm.base.notifications.NotificationChannelSpec
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationImportance
import com.stillswarm.base.notifications.NotificationScheduleCalculator

internal class NotificationPoster(
    private val context: Context,
    private val defaultSmallIconResId: Int,
) {
    private val appContext = context.applicationContext

    fun registerChannels(channels: List<NotificationChannelSpec>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        channels.forEach { spec ->
            val channel = NotificationChannel(
                spec.id,
                spec.name,
                spec.importance.toAndroidImportance(),
            ).apply {
                description = spec.description
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasPermission(): Boolean {
        val managerCompat = NotificationManagerCompat.from(appContext)
        if (!managerCompat.areNotificationsEnabled()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isChannelEnabled(channelId: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val channel = manager.getNotificationChannel(channelId) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    @SuppressLint("MissingPermission")
    fun post(
        id: String,
        content: NotificationContent,
    ): Boolean {
        if (!hasPermission() || !isChannelEnabled(content.channelId)) {
            return false
        }
        val smallIcon = content.smallIconResId ?: defaultSmallIconResId
        val notificationId = content.notificationId ?: NotificationScheduleCalculator.stableIntId(id)
        val pendingIntent = buildContentIntent(
            notificationId = notificationId,
            deepLinkUri = content.deepLinkUri,
        )
        val builder = NotificationCompat.Builder(appContext, content.channelId)
            .setSmallIcon(smallIcon)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
            .setAutoCancel(content.autoCancel)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (pendingIntent != null) {
            builder.setContentIntent(pendingIntent)
        }
        NotificationManagerCompat.from(appContext).notify(notificationId, builder.build())
        return true
    }

    private fun buildContentIntent(
        notificationId: Int,
        deepLinkUri: String?,
    ): PendingIntent? {
        val intent = if (!deepLinkUri.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(deepLinkUri)).apply {
                setPackage(appContext.packageName)
                addFlags(LAUNCH_FLAGS)
            }
        } else {
            appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.apply {
                addFlags(LAUNCH_FLAGS)
            }
        } ?: return null

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            flags,
        )
    }

    private fun NotificationImportance.toAndroidImportance(): Int =
        when (this) {
            NotificationImportance.MIN -> NotificationManager.IMPORTANCE_MIN
            NotificationImportance.LOW -> NotificationManager.IMPORTANCE_LOW
            NotificationImportance.DEFAULT -> NotificationManager.IMPORTANCE_DEFAULT
            NotificationImportance.HIGH -> NotificationManager.IMPORTANCE_HIGH
        }

    private companion object {
        const val LAUNCH_FLAGS =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}
