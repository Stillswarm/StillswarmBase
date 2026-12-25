package com.stillswarm.base.play.review

import android.app.Activity
import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import com.stillswarm.base.growth.ReviewLaunchOutcome
import com.stillswarm.base.growth.ReviewLauncher
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google Play In-App Review implementation of [ReviewLauncher].
 *
 * Uses `ReviewManagerFactory` with `context.applicationContext` and never retains the [Activity]
 * passed to [launchReview]. Per Play guidelines, any Play Store unavailability or API error returns
 * [ReviewLaunchOutcome.Unavailable] silently so normal app flow continues uninterrupted.
 */
class PlayReviewLauncher(
    context: Context,
) : ReviewLauncher {
    private val reviewManager: ReviewManager = ReviewManagerFactory.create(context.applicationContext)

    override suspend fun launchReview(activity: Activity): ReviewLaunchOutcome {
        if (activity.isFinishing || activity.isDestroyed) {
            return ReviewLaunchOutcome.Unavailable
        }
        return try {
            val reviewInfo = reviewManager.requestReviewFlow().awaitOrNull()
                ?: return ReviewLaunchOutcome.Unavailable
            if (activity.isFinishing || activity.isDestroyed) {
                return ReviewLaunchOutcome.Unavailable
            }
            reviewManager.launchReviewFlow(activity, reviewInfo).awaitOrNull()
            ReviewLaunchOutcome.Completed
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ReviewLaunchOutcome.Unavailable
        }
    }

    private suspend fun <T> Task<T>.awaitOrNull(): T? =
        suspendCancellableCoroutine { continuation ->
            addOnCompleteListener { task ->
                if (!continuation.isActive) return@addOnCompleteListener
                if (task.isSuccessful) {
                    continuation.resume(task.result)
                } else {
                    continuation.resume(null)
                }
            }
        }
}
