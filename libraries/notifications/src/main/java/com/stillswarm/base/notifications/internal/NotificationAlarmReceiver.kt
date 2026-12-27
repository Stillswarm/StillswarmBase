package com.stillswarm.base.notifications.internal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.stillswarm.base.notifications.StillswarmNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class NotificationAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scheduler = StillswarmNotifications.internalScheduler(appContext)
        val notificationId = intent.getStringExtra(NotificationAlarmEngine.EXTRA_NOTIFICATION_ID)

        receiverScope.launch {
            try {
                withTimeoutOrNull(RECEIVER_TIMEOUT_MILLIS) {
                    when (action) {
                        NotificationAlarmEngine.ACTION_ALARM_FIRED -> {
                            if (!notificationId.isNullOrBlank()) {
                                scheduler.onAlarmFired(notificationId)
                            }
                        }

                        Intent.ACTION_BOOT_COMPLETED,
                        Intent.ACTION_MY_PACKAGE_REPLACED,
                        Intent.ACTION_TIMEZONE_CHANGED,
                        Intent.ACTION_TIME_CHANGED,
                        ACTION_EXACT_ALARM_PERMISSION_CHANGED,
                        -> scheduler.rescheduleAll()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        const val RECEIVER_TIMEOUT_MILLIS = 8_000L
        val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
