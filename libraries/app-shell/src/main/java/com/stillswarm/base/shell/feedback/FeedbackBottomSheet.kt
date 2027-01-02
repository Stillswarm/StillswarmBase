package com.stillswarm.base.shell.feedback

import java.util.UUID
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import com.stillswarm.base.feedback.FeedbackCategory
import com.stillswarm.base.feedback.FeedbackDraft
import com.stillswarm.base.feedback.FeedbackScreenshot
import com.stillswarm.base.feedback.FeedbackValidationIssue
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.shell.LocalShellAnalytics
import com.stillswarm.base.shell.ShellAction
import com.stillswarm.base.shell.shellClick
import com.stillswarm.base.shell.R
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.StillswarmBaseTheme
import com.stillswarm.base.ui.components.AppBottomSheet
import com.stillswarm.base.ui.components.ButtonState
import com.stillswarm.base.ui.components.InlineButton
import com.stillswarm.base.ui.components.SuperButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackBottomSheet(
    submitting: Boolean,
    onDismiss: () -> Unit,
    session: FeedbackSession,
    rejected: Boolean,
    onSubmit: (FeedbackDraft, FeedbackScreenshot?, String) -> Unit,
) {
    var categoryIndex by rememberSaveable { mutableStateOf(0) }
    var message by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val categories = FeedbackCategory.entries
    val draft =
        FeedbackDraft(
            category = categories[categoryIndex],
            message = message,
            contact = contact.ifBlank { null },
        )
    // Rotation or a lost acknowledgement must not turn a retry of unchanged text into another issue.
    val reportId = rememberSaveable(draft) { UUID.randomUUID().toString() }
    var preview by remember { mutableStateOf<ScreenshotPreview?>(null) }
    var loading by remember { mutableStateOf(false) }
    val analytics = LocalShellAnalytics.current
    var details by rememberSaveable { mutableStateOf(false) }
    val issues = draft.validate()
    StillswarmBaseTheme {
        AppBottomSheet(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.stillswarm_feedback_title),
            content = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Dimens.medium),
                    content = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Dimens.xsmall),
                            content = {
                                categories.forEachIndexed { index, category ->
                                    FilterChip(
                                        selected = index == categoryIndex,
                                        onClick = {
                                            if (categoryIndex != index) {
                                                loading = false
                                                preview = null
                                                categoryIndex = index
                                            }
                                        },
                                        label = { Text(text = categoryLabel(category)) },
                                        enabled = !submitting,
                                    )
                                }
                            },
                        )
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = dimensionResource(R.dimen.stillswarm_feedback_message_min_height)),
                            enabled = !submitting,
                            label = { Text(text = stringResource(R.string.stillswarm_feedback_message_label)) },
                            isError = showErrors && issues.any { it != FeedbackValidationIssue.ContactTooLong },
                            supportingText = {
                                if (showErrors && issues.any { it != FeedbackValidationIssue.ContactTooLong }) {
                                    Text(text = stringResource(R.string.stillswarm_feedback_message_error))
                                }
                            },
                        )
                        OutlinedTextField(
                            value = contact,
                            onValueChange = { contact = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !submitting,
                            singleLine = true,
                            label = { Text(text = stringResource(R.string.stillswarm_feedback_contact_label)) },
                            isError = FeedbackValidationIssue.ContactTooLong in issues,
                            supportingText = {
                                if (FeedbackValidationIssue.ContactTooLong in issues) {
                                    Text(text = stringResource(R.string.stillswarm_feedback_contact_error))
                                }
                            },
                        )
                        if (draft.category == FeedbackCategory.Bug) {
                            val available by produceState(false, session) { value = session.screenshotsAvailable() }
                            if (available) {
                                FeedbackScreenshotPicker(
                                    enabled = !submitting && !loading,
                                    preview = preview,
                                    onChange = { preview = it },
                                    onLoading = { loading = it },
                                )
                            }
                        }
                        InlineButton(
                            text = stringResource(R.string.stillswarm_feedback_details),
                            onClick = {
                                details = !details
                                analytics.shellClick(ShellAction.FeedbackDetails)
                            },
                        )
                        if (details) {
                            Text(
                                text = stringResource(R.string.stillswarm_feedback_disclosure),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (rejected) {
                            Text(
                                text = stringResource(R.string.stillswarm_feedback_rejected),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        SuperButton(
                            text = stringResource(R.string.stillswarm_feedback_send),
                            onClick = {
                                showErrors = true
                                if (issues.isEmpty() && !loading) {
                                    onSubmit(draft, preview?.let { FeedbackScreenshot(it.jpeg) }, reportId)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            state = when {
                                submitting -> ButtonState.Loading
                                loading -> ButtonState.Disabled
                                else -> ButtonState.Enabled
                            },
                            loadingText = stringResource(R.string.stillswarm_feedback_sending),
                        )
                        InlineButton(
                            text = stringResource(R.string.stillswarm_feedback_cancel),
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                            state = if (submitting) ButtonState.Disabled else ButtonState.Enabled,
                        )
                    },
                )
            },
        )
    }
}

@Composable
private fun categoryLabel(category: FeedbackCategory): String =
    stringResource(
        when (category) {
            FeedbackCategory.Bug -> R.string.stillswarm_feedback_category_bug
            FeedbackCategory.Feature -> R.string.stillswarm_feedback_category_feature
            FeedbackCategory.Ux -> R.string.stillswarm_feedback_category_ux
        },
    )
