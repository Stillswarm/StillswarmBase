package com.stillswarm.base.shell.growth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.growth.PlayStoreListingOpener
import com.stillswarm.base.growth.ReviewLauncher
import com.stillswarm.base.growth.ReviewSession
import com.stillswarm.base.growth.StoreListingOpener
import com.stillswarm.base.growth.UpdateGateSession
import com.stillswarm.base.growth.UpdateGateState
import com.stillswarm.base.growth.UpdateRequirement
import com.stillswarm.base.shell.R
import com.stillswarm.base.shell.feedback.LocalFeedbackController
import com.stillswarm.base.ui.components.AppSnackbarHost
import com.stillswarm.base.ui.components.showAppSnackbar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Provides explicit store-listing opener for "Rate on Google Play" rows in shared pages. */
val LocalStoreListingOpener = staticCompositionLocalOf<StoreListingOpener?> { null }

/**
 * Root growth coordinator installed inside `FeedbackHost` around the app's `NavHost`.
 *
 * Enforces priority order:
 * 1. Waits for config to finish loading before evaluating lower-priority nudges.
 * 2. Shows Force / Soft update dialog first and holds review/feedback nudges while blocked.
 * 3. Launches Play In-App Review silently when `RESUMED` and eligible (consuming quota first).
 * 4. Shows a throttled friction snackbar offering "Send feedback" via `LocalFeedbackController`.
 */
@Composable
fun GrowthHost(
    modifier: Modifier = Modifier,
    updateGateSession: UpdateGateSession? = null,
    reviewSession: ReviewSession? = null,
    reviewLauncher: ReviewLauncher? = null,
    storeListingOpener: StoreListingOpener = PlayStoreListingOpener(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val feedbackController = LocalFeedbackController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()

    val fallbackUpdateFlow = remember {
        MutableStateFlow(
            UpdateGateState(
                requirement = UpdateRequirement.UpToDate,
                configLoaded = true,
            ),
        )
    }
    val updateState by (updateGateSession?.state ?: fallbackUpdateFlow).collectAsStateWithLifecycle()

    val canShowLowerPriorityNudges =
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
            updateState.configLoaded &&
            updateState.requirement is UpdateRequirement.UpToDate

    if (reviewSession != null) {
        val reviewState by reviewSession.state.collectAsStateWithLifecycle()
        val issueMessage = stringResource(R.string.stillswarm_growth_issue_snackbar)
        val sendFeedbackLabel = stringResource(R.string.stillswarm_feedback_action)

        LaunchedEffect(canShowLowerPriorityNudges, reviewState.shouldRequestReview, reviewLauncher) {
            if (!canShowLowerPriorityNudges || !reviewState.shouldRequestReview || reviewLauncher == null) {
                return@LaunchedEffect
            }
            val activity = context.findActivity() ?: return@LaunchedEffect
            if (reviewSession.consumeReviewTrigger()) {
                reviewLauncher.launchReview(activity)
            }
        }

        LaunchedEffect(canShowLowerPriorityNudges, reviewState.pendingFeedbackNudge, feedbackController) {
            if (!canShowLowerPriorityNudges || !reviewState.pendingFeedbackNudge) {
                return@LaunchedEffect
            }
            reviewSession.dismissFeedbackNudge()
            if (feedbackController == null) return@LaunchedEffect

            val result = snackbarHostState.showAppSnackbar(
                message = issueMessage,
                duration = SnackbarDuration.Short,
                actionLabel = sendFeedbackLabel,
            )
            if (result == SnackbarResult.ActionPerformed) {
                feedbackController.show()
            }
        }
    }

    Box(
        modifier = modifier,
        content = {
            CompositionLocalProvider(
                values = arrayOf(LocalStoreListingOpener provides storeListingOpener),
                content = content,
            )
            AppSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            UpdateGateDialog(
                requirement = updateState.requirement,
                onUpdateClick = { storeListingOpener.openStoreListing(context) },
                onSnoozeClick = {
                    if (updateGateSession != null) {
                        scope.launch { updateGateSession.snoozeSoftUpdate() }
                    }
                },
            )
        },
    )
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
