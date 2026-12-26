package com.stillswarm.base.shell.growth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
 * 1. Shows Force / Soft update dialog immediately once local config loads (including offline cache).
 * 2. Holds lower-priority review/feedback nudges until remote config settles and no update blocks.
 * 3. Launches Play In-App Review silently when `RESUMED` and eligible (consuming quota first).
 * 4. Shows a throttled friction snackbar offering "Send feedback" via `LocalFeedbackController`.
 */
@Composable
fun GrowthHost(
    modifier: Modifier = Modifier,
    updateGateSession: UpdateGateSession? = null,
    reviewSession: ReviewSession? = null,
    reviewLauncher: ReviewLauncher? = null,
    storeListingOpener: StoreListingOpener = remember { PlayStoreListingOpener() },
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val feedbackController = LocalFeedbackController.current
    val currentFeedbackController by rememberUpdatedState(feedbackController)
    val currentReviewLauncher by rememberUpdatedState(reviewLauncher)
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()

    val fallbackUpdateFlow = remember {
        MutableStateFlow(
            UpdateGateState(
                requirement = UpdateRequirement.UpToDate,
                configLoaded = true,
                remoteConfigSettled = true,
            ),
        )
    }
    val updateState by (updateGateSession?.state ?: fallbackUpdateFlow).collectAsStateWithLifecycle()

    val canShowLowerPriorityNudges =
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
            updateState.remoteConfigSettled &&
            updateState.requirement is UpdateRequirement.UpToDate

    if (reviewSession != null) {
        val reviewState by reviewSession.state.collectAsStateWithLifecycle()
        val issueMessage = stringResource(R.string.stillswarm_growth_issue_snackbar)
        val sendFeedbackLabel = stringResource(R.string.stillswarm_feedback_action)

        val hasReviewLauncher = reviewLauncher != null
        LaunchedEffect(canShowLowerPriorityNudges, reviewState.shouldRequestReview, hasReviewLauncher) {
            val launcher = currentReviewLauncher
            if (!canShowLowerPriorityNudges || !reviewState.shouldRequestReview || launcher == null) {
                return@LaunchedEffect
            }
            val activity = context.findActivity() ?: return@LaunchedEffect
            // Run on the host coroutine scope so clearing shouldRequestReview cannot self-cancel IPC.
            scope.launch {
                if (reviewSession.consumeReviewTrigger()) {
                    launcher.launchReview(activity)
                }
            }
        }

        val hasFeedbackController = feedbackController != null
        LaunchedEffect(canShowLowerPriorityNudges, reviewState.pendingFeedbackNudge, hasFeedbackController) {
            if (!canShowLowerPriorityNudges || !reviewState.pendingFeedbackNudge || currentFeedbackController == null) {
                return@LaunchedEffect
            }
            reviewSession.dismissFeedbackNudge()
            // Run on the host coroutine scope so clearing pendingFeedbackNudge cannot tear down the snackbar.
            scope.launch {
                val result = snackbarHostState.showAppSnackbar(
                    message = issueMessage,
                    duration = SnackbarDuration.Short,
                    actionLabel = sendFeedbackLabel,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    currentFeedbackController?.show()
                }
            }
        }
    }

    Box(modifier = modifier) {
        CompositionLocalProvider(LocalStoreListingOpener provides storeListingOpener) {
            content()
        }
        AppSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding(),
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
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
