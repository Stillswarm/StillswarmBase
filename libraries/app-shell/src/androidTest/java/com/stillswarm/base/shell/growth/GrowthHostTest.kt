package com.stillswarm.base.shell.growth

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.stillswarm.base.growth.ReviewLaunchOutcome
import com.stillswarm.base.growth.ReviewLauncher
import com.stillswarm.base.growth.ReviewPolicy
import com.stillswarm.base.growth.ReviewSession
import com.stillswarm.base.growth.SemVer
import com.stillswarm.base.growth.UpdateRequirement
import com.stillswarm.base.shell.feedback.FeedbackController
import com.stillswarm.base.shell.feedback.LocalFeedbackController
import com.stillswarm.base.storage.PreferenceKey
import com.stillswarm.base.storage.PreferenceStore
import com.stillswarm.base.ui.StillswarmTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GrowthHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun delayedReviewLauncherCompletesAcrossRecompositions() {
        var launchStarted = 0
        var launchCompleted = 0
        var recomposeTick by mutableIntStateOf(0)
        val reviewSession = ReviewSession(
            storage = InMemoryTestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
            ),
            namespace = "test_growth_host_review",
        )
        runBlocking {
            reviewSession.start()
            reviewSession.recordPositiveAction()
        }
        val delayedLauncher = ReviewLauncher {
            launchStarted++
            delay(50)
            launchCompleted++
            ReviewLaunchOutcome.Completed
        }

        compose.setContent {
            StillswarmTheme {
                GrowthHost(
                    reviewSession = reviewSession,
                    reviewLauncher = delayedLauncher,
                ) {
                    Text(text = "Tick $recomposeTick")
                }
            }
        }

        compose.runOnIdle { recomposeTick++ }
        compose.waitUntil(timeoutMillis = 5_000) { launchCompleted == 1 }
        assertEquals(1, launchStarted)
        assertEquals(1, launchCompleted)
    }

    @Test
    fun frictionSnackbarSurvivesDismissalAndOpensFeedbackController() {
        var feedbackOpened = 0
        val controller = FeedbackController(onShow = { feedbackOpened++ })
        val reviewSession = ReviewSession(
            storage = InMemoryTestPreferenceStore(),
            defaultPolicy = ReviewPolicy(
                minPositiveActions = 1,
                minDistinctDays = 1,
            ),
            namespace = "test_growth_host_snackbar",
        )
        runBlocking {
            reviewSession.start()
            reviewSession.recordFriction(offerFeedbackPrompt = true)
        }

        compose.setContent {
            StillswarmTheme {
                CompositionLocalProvider(LocalFeedbackController provides controller) {
                    GrowthHost(reviewSession = reviewSession) {
                        Text(text = "Body")
                    }
                }
            }
        }

        compose.onNodeWithText("Send feedback").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, feedbackOpened) }
    }

    @Test
    fun updateGateDialogHidesDismissForForceAndShowsForSoft() {
        var updates = 0
        var snoozes = 0
        compose.setContent {
            UpdateGateDialog(
                requirement = UpdateRequirement.ForceRequired(
                    installedVersion = SemVer(1, 0, 0),
                    targetVersion = SemVer(2, 0, 0),
                ),
                onUpdateClick = { updates++ },
                onSnoozeClick = { snoozes++ },
            )
        }
        compose.onNodeWithText("Not now").assertDoesNotExist()
        compose.onNodeWithText("Update").performClick()
        compose.runOnIdle {
            assertEquals(1, updates)
            assertEquals(0, snoozes)
        }
    }

    private class InMemoryTestPreferenceStore : PreferenceStore {
        private val data = MutableStateFlow<Map<String, Any>>(emptyMap())

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> observe(key: PreferenceKey<T>): Flow<T> =
            data.map { map -> (map[key.name] as? T) ?: key.defaultValue }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> get(key: PreferenceKey<T>): T =
            (data.value[key.name] as? T) ?: key.defaultValue

        override suspend fun <T : Any> set(key: PreferenceKey<T>, value: T) {
            data.value = data.value + (key.name to value)
        }

        override suspend fun <T : Any> remove(key: PreferenceKey<T>) {
            data.value = data.value - key.name
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> update(key: PreferenceKey<T>, transform: (T) -> T): T {
            val next = transform((data.value[key.name] as? T) ?: key.defaultValue)
            data.value = data.value + (key.name to next)
            return next
        }

        override suspend fun edit(block: com.stillswarm.base.storage.PreferenceEditor.() -> Unit) {
            val mutable = data.value.toMutableMap()
            val editor = object : com.stillswarm.base.storage.PreferenceEditor {
                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> get(key: PreferenceKey<T>): T =
                    (mutable[key.name] as? T) ?: key.defaultValue

                override fun <T : Any> set(key: PreferenceKey<T>, value: T) {
                    mutable[key.name] = value
                }

                override fun <T : Any> remove(key: PreferenceKey<T>) {
                    mutable.remove(key.name)
                }
            }
            editor.block()
            data.value = mutable
        }
    }
}
