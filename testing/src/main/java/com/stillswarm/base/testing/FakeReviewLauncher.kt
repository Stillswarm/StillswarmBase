package com.stillswarm.base.testing

import android.app.Activity
import com.stillswarm.base.growth.ReviewLaunchOutcome
import com.stillswarm.base.growth.ReviewLauncher

/** Deterministic in-memory [ReviewLauncher] for unit tests and demos. */
class FakeReviewLauncher(
    var outcome: ReviewLaunchOutcome = ReviewLaunchOutcome.Completed,
) : ReviewLauncher {
    var launchCount: Int = 0
        private set

    override suspend fun launchReview(activity: Activity): ReviewLaunchOutcome {
        launchCount += 1
        return outcome
    }

    fun reset() {
        launchCount = 0
    }
}
