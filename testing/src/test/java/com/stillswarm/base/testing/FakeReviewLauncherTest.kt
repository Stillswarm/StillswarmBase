package com.stillswarm.base.testing

import android.app.Activity
import com.stillswarm.base.growth.ReviewLaunchOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeReviewLauncherTest {
    @Test
    fun recordsLaunchesReturnsConfiguredOutcomeAndResets() = runTest {
        val launcher = FakeReviewLauncher()
        val activity = Activity()

        assertEquals(ReviewLaunchOutcome.Completed, launcher.launchReview(activity))
        assertEquals(1, launcher.launchCount)

        launcher.outcome = ReviewLaunchOutcome.Unavailable
        assertEquals(ReviewLaunchOutcome.Unavailable, launcher.launchReview(activity))
        assertEquals(2, launcher.launchCount)

        launcher.reset()
        assertEquals(0, launcher.launchCount)
    }
}
