package com.stillswarm.base.growth

import com.stillswarm.base.config.ConfigSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewSessionTest {
    private val oneDayMs = 24L * 60L * 60L * 1_000L

    @Test
    fun requiresBothPositiveActionsAndDistinctActiveDays() = runTest {
        var nowMs = 100L * oneDayMs
        val session = ReviewSession(
            storage = TestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 5,
                minDistinctDays = 3,
            ),
            clockMillis = { nowMs },
            namespace = "test_thresholds",
        )
        session.start()

        repeat(5) { session.recordPositiveAction() }
        assertEquals(5, session.state.value.positiveActions)
        assertEquals(1, session.state.value.distinctActiveDays)
        assertFalse(session.state.value.shouldRequestReview)

        nowMs += oneDayMs
        session.recordPositiveAction()
        assertEquals(2, session.state.value.distinctActiveDays)
        assertFalse(session.state.value.shouldRequestReview)

        nowMs += oneDayMs
        session.recordPositiveAction()
        assertEquals(3, session.state.value.distinctActiveDays)
        assertTrue(session.state.value.shouldRequestReview)
    }

    @Test
    fun consumeReviewTriggerStartsCooldownAndEnforcesYearlyCap() = runTest {
        var nowMs = 1_000L * oneDayMs
        val storage = TestPreferenceStore()
        val session = ReviewSession(
            storage = storage,
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
                cooldownDays = 90,
                maxPromptsPerYear = 2,
            ),
            clockMillis = { nowMs },
            namespace = "test_quota",
        )
        session.start()
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)

        // First claim succeeds and immediately clears eligibility.
        assertTrue(session.consumeReviewTrigger())
        assertFalse(session.state.value.shouldRequestReview)
        assertFalse(session.consumeReviewTrigger())

        // During 90-day cooldown, new actions stay suppressed.
        nowMs += 45L * oneDayMs
        session.recordPositiveAction()
        assertFalse(session.state.value.shouldRequestReview)

        // After 90 days, second claim succeeds.
        nowMs += 50L * oneDayMs
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)
        assertTrue(session.consumeReviewTrigger())
        assertEquals(2, session.state.value.promptsInLastYear)

        // Third attempt within the same 365-day window is blocked by maxPromptsPerYear = 2.
        nowMs += 100L * oneDayMs
        session.recordPositiveAction()
        assertFalse(session.state.value.shouldRequestReview)

        // Once the oldest prompt ages past 365 days, eligibility returns.
        nowMs += 200L * oneDayMs
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)
    }

    @Test
    fun frictionSuppressesReviewAndThrottlesSnackbarOncePerSession() = runTest {
        var nowMs = 500L * oneDayMs
        val session = ReviewSession(
            storage = TestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
                frictionSuppressionDays = 14,
            ),
            clockMillis = { nowMs },
            namespace = "test_friction",
        )
        session.start()
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)

        // First friction event suppresses review and raises snackbar nudge.
        session.recordFriction(offerFeedbackPrompt = true)
        assertFalse(session.state.value.shouldRequestReview)
        assertTrue(session.state.value.pendingFeedbackNudge)
        session.dismissFeedbackNudge()

        // Second friction event in same session refreshes suppression but does not re-spam snackbar.
        nowMs += oneDayMs
        session.recordFriction(offerFeedbackPrompt = true)
        assertFalse(session.state.value.pendingFeedbackNudge)

        // Still suppressed inside 14-day window.
        nowMs += 10L * oneDayMs
        session.recordPositiveAction()
        assertFalse(session.state.value.shouldRequestReview)

        // Eligible again after 14 days without friction.
        nowMs += 5L * oneDayMs
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)
    }

    @Test
    fun openingFeedbackSheetSuppressesReviewAndClearsNudge() = runTest {
        val nowMs = 600L * oneDayMs
        val session = ReviewSession(
            storage = TestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
                frictionSuppressionDays = 14,
            ),
            clockMillis = { nowMs },
            namespace = "test_feedback_open",
        )
        session.start()
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)

        session.recordFeedbackOpened()
        assertFalse(session.state.value.shouldRequestReview)
        assertFalse(session.state.value.pendingFeedbackNudge)
    }

    @Test
    fun remoteConfigKillSwitchDisablesReviewEligibility() = runTest {
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = ReviewConfigKeys.all,
            storage = storage,
            namespace = "test_kill_switch",
        )
        config.start()
        config.setOverride(ReviewConfigKeys.promptEnabled, false)
        config.setOverride(ReviewConfigKeys.minPositiveActions, 1)
        config.setOverride(ReviewConfigKeys.minDistinctDays, 1)

        val session = ReviewSession(
            storage = storage,
            configSession = config,
            namespace = "test_kill_switch",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.start() }
        session.recordPositiveAction()
        assertFalse(session.state.value.shouldRequestReview)
        job.cancel()
    }

    @Test
    fun remoteConfigKillSwitchUpdatesAlreadyStartedSessionReactively() = runTest {
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = ReviewConfigKeys.all,
            storage = storage,
            namespace = "test_reactive_kill",
        )
        config.start()
        config.setOverride(ReviewConfigKeys.minPositiveActions, 1)
        config.setOverride(ReviewConfigKeys.minDistinctDays, 1)

        val session = ReviewSession(
            storage = storage,
            configSession = config,
            namespace = "test_reactive_kill",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.start() }
        session.recordPositiveAction()
        assertTrue(session.state.value.shouldRequestReview)

        config.setOverride(ReviewConfigKeys.promptEnabled, false)
        assertFalse(session.state.value.shouldRequestReview)

        config.setOverride(ReviewConfigKeys.promptEnabled, true)
        assertTrue(session.state.value.shouldRequestReview)
        job.cancel()
    }

    @Test
    fun activeDaysHistoryIsNotTruncatedToCurrentMinDistinctDays() = runTest {
        var nowMs = 100L * oneDayMs
        val session = ReviewSession(
            storage = TestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 3,
            ),
            clockMillis = { nowMs },
            namespace = "test_days_cap",
        )
        session.start()

        repeat(7) {
            session.recordPositiveAction()
            nowMs += oneDayMs
        }

        assertEquals(7, session.state.value.distinctActiveDays)
    }

    @Test
    fun backwardClockSkewPreservesPromptHistoryAndCooldown() = runTest {
        var nowMs = 1_000L * oneDayMs
        val session = ReviewSession(
            storage = TestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
                cooldownDays = 90,
                maxPromptsPerYear = 3,
            ),
            clockMillis = { nowMs },
            namespace = "test_clock_skew",
        )
        session.start()
        session.recordPositiveAction()
        assertTrue(session.consumeReviewTrigger())
        assertEquals(1, session.state.value.promptsInLastYear)

        // Simulate a backward NTP/manual clock jump.
        nowMs -= 2L * oneDayMs
        session.recordPositiveAction()
        assertEquals(1, session.state.value.promptsInLastYear)
        assertFalse(session.state.value.shouldRequestReview)
    }
}
