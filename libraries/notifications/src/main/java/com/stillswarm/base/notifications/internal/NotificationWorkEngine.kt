package com.stillswarm.base.notifications.internal

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.stillswarm.base.notifications.StillswarmNotifications
import java.util.concurrent.TimeUnit

internal interface WorkSchedulerBackend {
    fun enqueueOneTime(
        id: String,
        delayMillis: Long,
    )

    fun enqueuePeriodic(
        id: String,
        intervalMinutes: Long,
        initialDelayMinutes: Long,
    )

    fun cancelWork(id: String)
}

internal class NotificationWorkEngine(
    private val context: Context,
) : WorkSchedulerBackend {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context.applicationContext)

    override fun enqueueOneTime(
        id: String,
        delayMillis: Long,
    ) {
        val request = OneTimeWorkRequestBuilder<NotificationDeliveryWorker>()
            .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_NOTIFICATION_ID to id))
            .build()
        workManager.enqueueUniqueWork(
            uniqueWorkName = uniqueName(id),
            existingWorkPolicy = ExistingWorkPolicy.REPLACE,
            request = request,
        )
    }

    override fun enqueuePeriodic(
        id: String,
        intervalMinutes: Long,
        initialDelayMinutes: Long,
    ) {
        val request = PeriodicWorkRequestBuilder<NotificationDeliveryWorker>(
            repeatInterval = intervalMinutes,
            repeatIntervalTimeUnit = TimeUnit.MINUTES,
        )
            .setInitialDelay(initialDelayMinutes.coerceAtLeast(0L), TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_NOTIFICATION_ID to id))
            .build()
        workManager.enqueueUniquePeriodicWork(
            uniqueWorkName = uniqueName(id),
            existingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
            request = request,
        )
    }

    override fun cancelWork(id: String) {
        workManager.cancelUniqueWork(uniqueName(id))
    }

    private fun uniqueName(id: String): String = "$WORK_NAME_PREFIX$id"

    companion object {
        const val KEY_NOTIFICATION_ID = "notification_id"
        private const val WORK_NAME_PREFIX = "stillswarm_notif_"
    }
}

internal class NotificationDeliveryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(NotificationWorkEngine.KEY_NOTIFICATION_ID) ?: return Result.failure()
        val scheduler = StillswarmNotifications.internalScheduler(applicationContext)
        scheduler.onWorkTriggered(id)
        return Result.success()
    }
}
