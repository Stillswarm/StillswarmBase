package com.stillswarm.base.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.stillswarm.base.ui.Dimens

/** Small data for the optional button in [AppEmptyState] / [AppErrorState]. */
class AppStatusAction(
    val text: String,
    val onClick: () -> Unit,
)

/** Centered spinner with an optional message. Pass e.g. `Modifier.fillMaxSize()` for full-screen. */
@Composable
fun AppLoadingState(
    modifier: Modifier = Modifier,
    message: String? = null,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = {
            CircularProgressIndicator(
                modifier = Modifier.size(Dimens.progressSize),
                strokeWidth = Dimens.progressStrokeWidth,
            )
            if (message != null) {
                Text(
                    text = message,
                    modifier = Modifier.padding(top = Dimens.medium),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
    )
}

/** Centered empty-content placeholder with optional icon, message, and one action. */
@Composable
fun AppEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: (@Composable () -> Unit)? = null,
    action: AppStatusAction? = null,
) {
    StatusScreen(
        title = title,
        modifier = modifier,
        message = message,
        icon = icon,
        action = action,
    )
}

/**
 * Centered failure placeholder. Supply [action] for a retry button and drive `actionState` while
 * the retry is running; the title and message stay visible, so the screen does not flash.
 */
@Composable
fun AppErrorState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: (@Composable () -> Unit)? = null,
    action: AppStatusAction? = null,
    actionState: ButtonState = ButtonState.Enabled,
) {
    StatusScreen(
        title = title,
        modifier = modifier,
        message = message,
        icon = icon,
        action = action,
        actionState = actionState,
    )
}

@Composable
private fun StatusScreen(
    title: String,
    modifier: Modifier,
    message: String?,
    icon: (@Composable () -> Unit)?,
    action: AppStatusAction?,
    actionState: ButtonState = ButtonState.Enabled,
) {
    Column(
        modifier = modifier.padding(Dimens.xlarge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = {
            Column(
                modifier = Modifier.widthIn(max = Dimens.dialogMaxWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Dimens.small),
                content = {
                    if (icon != null) {
                        Box(
                            modifier = Modifier.size(Dimens.statusIconSize),
                            contentAlignment = Alignment.Center,
                            content = { icon() },
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    if (message != null) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (action != null) {
                        InlineButton(
                            text = action.text,
                            onClick = action.onClick,
                            state = actionState,
                            modifier = Modifier.padding(top = Dimens.small),
                        )
                    }
                },
            )
        },
    )
}
