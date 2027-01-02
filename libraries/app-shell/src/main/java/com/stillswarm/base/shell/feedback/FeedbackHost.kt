package com.stillswarm.base.shell.feedback

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.feedback.FeedbackSubmitResult
import com.stillswarm.base.feedback.ScreenshotOutcome
import com.stillswarm.base.shell.LocalShellAnalytics
import com.stillswarm.base.shell.ShellAction
import com.stillswarm.base.shell.ShellImpression
import com.stillswarm.base.shell.shellClick
import com.stillswarm.base.shell.R
import com.stillswarm.base.ui.components.AppSnackbarHost
import com.stillswarm.base.ui.components.showAppSnackbar
import kotlinx.coroutines.launch

/** Lets shared pages open the feedback sheet. Provided by [FeedbackHost]; null when none is installed. */
class FeedbackController internal constructor(private val onShow: () -> Unit) {
    fun show() = onShow()
}

val LocalFeedbackController = staticCompositionLocalOf<FeedbackController?> { null }

/**
 * Install once near the app root (around the NavHost). Provides [LocalFeedbackController], shows the
 * feedback sheet and result snackbar, and flushes the offline queue each time the app resumes.
 */
@Composable
fun FeedbackHost(
    session: FeedbackSession,
    modifier: Modifier = Modifier,
    onFeedbackOpened: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (!session.enabled) {
        content()
        return
    }
    val analytics = LocalShellAnalytics.current
    var visible by rememberSaveable { mutableStateOf(false) }
    var rejected by rememberSaveable { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentOnFeedbackOpened by rememberUpdatedState(onFeedbackOpened)
    val controller = remember(analytics) {
        FeedbackController(
            onShow = {
                analytics.shellClick(ShellAction.Feedback)
                visible = true
                currentOnFeedbackOpened?.invoke()
            },
        )
    }
    val sentText = stringResource(R.string.stillswarm_feedback_sent)
    val queuedText = stringResource(R.string.stillswarm_feedback_queued)
    val storedText = stringResource(R.string.stillswarm_screenshot_sent)
    val omittedText = stringResource(R.string.stillswarm_screenshot_omitted)
    val unknownText = stringResource(R.string.stillswarm_screenshot_unknown)
    val queuedTextOnly = stringResource(R.string.stillswarm_screenshot_queued)

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        scope.launch { session.flushPending() }
    }

    Box(
        modifier = modifier,
        content = {
            CompositionLocalProvider(
                values = arrayOf(LocalFeedbackController provides controller),
                content = content,
            )
            AppSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            if (visible) {
                ShellImpression(ShellAction.Feedback)
                FeedbackBottomSheet(
                    session = session,
                    rejected = rejected,
                    submitting = submitting,
                    onDismiss = {
                        if (!submitting) {
                            visible = false
                            rejected = false
                        }
                    },
                ) { draft, screenshot, reportId ->
                    if (!submitting) {
                        submitting = true
                        rejected = false
                        analytics.shellClick(ShellAction.SubmitFeedback)
                        scope.launch {
                            val receipt = try {
                                session.submitReport(
                                    draft = draft,
                                    requestScreenshot = screenshot != null,
                                    reportId = reportId,
                                )
                            } finally {
                                submitting = false
                            }
                            if (receipt.result !is FeedbackSubmitResult.Sent &&
                                receipt.result != FeedbackSubmitResult.QueuedOffline
                            ) {
                                rejected = true
                                return@launch
                            }
                            visible = false
                            val message = when {
                                receipt.result == FeedbackSubmitResult.QueuedOffline ->
                                    if (screenshot == null) queuedText else queuedTextOnly
                                screenshot == null -> sentText
                                else -> when (receipt.attach(screenshot)) {
                                    ScreenshotOutcome.Stored -> storedText
                                    ScreenshotOutcome.Omitted -> omittedText
                                    ScreenshotOutcome.Unconfirmed -> unknownText
                                }
                            }
                            snackbarHostState.showAppSnackbar(message = message)
                        }
                    }
                }
            }
        },
    )
}
