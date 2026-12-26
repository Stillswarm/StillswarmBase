package com.stillswarm.base.shell.feedback

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.stillswarm.base.feedback.FeedbackDraft
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.feedback.FeedbackSubmitResult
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
    var visible by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentOnFeedbackOpened by rememberUpdatedState(onFeedbackOpened)
    val controller = remember {
        FeedbackController(
            onShow = {
                visible = true
                currentOnFeedbackOpened?.invoke()
            },
        )
    }
    val sentText = stringResource(R.string.stillswarm_feedback_sent)
    val queuedText = stringResource(R.string.stillswarm_feedback_queued)
    val rejectedText = stringResource(R.string.stillswarm_feedback_rejected)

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
                FeedbackBottomSheet(
                    submitting = submitting,
                    onDismiss = { if (!submitting) visible = false },
                    onSubmit = submit@{ draft: FeedbackDraft ->
                        if (submitting) return@submit
                        submitting = true
                        scope.launch {
                            val result =
                                try {
                                    session.submit(draft)
                                } finally {
                                    submitting = false
                                }
                            if (result !is FeedbackSubmitResult.InvalidDraft) visible = false
                            val message =
                                when (result) {
                                    is FeedbackSubmitResult.Sent -> sentText
                                    FeedbackSubmitResult.QueuedOffline -> queuedText
                                    FeedbackSubmitResult.Rejected -> rejectedText
                                    is FeedbackSubmitResult.InvalidDraft -> null
                                }
                            if (message != null) snackbarHostState.showAppSnackbar(message = message)
                        }
                    },
                )
            }
        },
    )
}
