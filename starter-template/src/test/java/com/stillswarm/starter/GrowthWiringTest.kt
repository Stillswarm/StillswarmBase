package com.stillswarm.starter

import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.growth.ReviewPolicy
import com.stillswarm.base.growth.ReviewSession
import com.stillswarm.base.growth.UpdateConfigKeys
import com.stillswarm.base.growth.UpdateGateSession
import com.stillswarm.base.growth.UpdateRequirement
import com.stillswarm.base.testing.InMemoryPreferenceStore
import com.stillswarm.starter.config.AppConfigKeys
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GrowthWiringTest {
    @Test
    fun starterConfigKeysRegisterUpdateAndReviewKeys() = runTest {
        val storage = InMemoryPreferenceStore()
        val config = ConfigSession(
            keys = AppConfigKeys.all,
            storage = storage,
            namespace = "test_starter_growth",
        )
        config.start()
        config.setOverride(UpdateConfigKeys.minSupportedVersion, "2.0.0")

        val gate = UpdateGateSession(
            installedVersionName = "0.1.0",
            configSession = config,
            storage = storage,
            namespace = "test_starter_growth",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        assertTrue(gate.state.value.configLoaded)
        assertTrue(gate.state.value.requirement is UpdateRequirement.ForceRequired)
        job.cancel()
    }

    @Test
    fun reviewSessionSuppressesAfterFeedbackOpened() = runTest {
        val storage = InMemoryPreferenceStore()
        val review = ReviewSession(
            storage = storage,
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
            ),
            namespace = "test_starter_review",
        )
        review.start()
        review.recordPositiveAction()
        assertTrue(review.state.value.shouldRequestReview)

        review.recordFeedbackOpened()
        assertFalse(review.state.value.shouldRequestReview)
    }
}
