package com.stillswarm.base.growth

import android.app.Activity

/** Outcome returned by [ReviewLauncher.launchReview]. Never surface errors to users. */
enum class ReviewLaunchOutcome {
    Completed,
    Unavailable,
}

/**
 * Launches a store in-app review flow using a transient [Activity].
 *
 * Implementations must never retain the [Activity] reference and must never report failures to the
 * user. For the Google Play implementation, use `PlayReviewLauncher` from
 * `:integrations:play-review`.
 */
fun interface ReviewLauncher {
    suspend fun launchReview(activity: Activity): ReviewLaunchOutcome
}
