package com.stillswarm.base.notifications.internal

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.stillswarm.base.notifications.AlarmPrecision
import com.stillswarm.base.notifications.NotificationScheduleCalculator

internal interface AlarmSchedulerBackend {
    fun canScheduleExactAlarms(): Boolean

    fun scheduleAlarm(
        id: String,
        triggerAtMillis: Long,
        precision: AlarmPrecision,
    ): Boolean

    fun cancelAlarm(id: String)
}

internal class NotificationAlarmEngine(
    private val context: Context,
) : AlarmSchedulerBackend {
    private val appContext = context.applicationContext
    private val alarmManager: AlarmManager?
        get() = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    override fun canScheduleExactAlarms(): Boolean {
        val manager = alarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun scheduleAlarm(
        id: String,
        triggerAtMillis: Long,
        precision: AlarmPrecision,
    ): Boolean {
        val manager = alarmManager ?: return false
        val pendingIntent = buildPendingIntent(id = id, createIfMissing = true) ?: return false
        val shouldUseExact = precision == AlarmPrecision.EXACT_IF_PERMITTED && canScheduleExactAlarms()
        return if (shouldUseExact) {
            try {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
                true
            } catch (_: SecurityException) {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
                false
            }
        } else {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
            false
        }
    }

    override fun cancelAlarm(id: String) {
        val manager = alarmManager ?: return
        val pendingIntent = buildPendingIntent(id = id, createIfMissing = false) ?: return
        manager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(
        id: String,
        createIfMissing: Boolean,
    ): PendingIntent? {
        val intent = Intent(appContext, NotificationAlarmReceiver::class.java).apply {
            action = ACTION_ALARM_FIRED
            setPackage(appContext.packageName)
            putExtra(EXTRA_NOTIFICATION_ID, id)
        }
        val baseFlags = if (createIfMissing) {
            PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_NO_CREATE
        }
        val requestCode = NotificationScheduleCalculator.stableIntId(id)
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            baseFlags or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_ALARM_FIRED = "com.stillswarm.base.notifications.ACTION_ALARM_FIRED"
        const val EXTRA_NOTIFICATION_ID = "com.stillswarm.base.notifications.EXTRA_NOTIFICATION_ID"
    }
}
