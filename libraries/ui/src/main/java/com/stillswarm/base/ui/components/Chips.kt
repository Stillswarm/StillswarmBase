package com.stillswarm.base.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.stillswarm.base.ui.R

/**
 * Selection filter chip. With no [leadingIcon] the Material built-in checkmark appears when
 * selected; supply a custom icon to replace it.
 */
@Composable
fun AppFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        label = { Text(text = label) },
        leadingIcon = leadingIcon,
    )
}

/** Action chip for one-tap assist actions. */
@Composable
fun AppAssistChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    AssistChip(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        label = { Text(text = label) },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
    )
}

/**
 * Removable selection chip (e.g. an applied filter token). The trailing dismiss target is
 * supplied only when [onDismiss] is non-null and is disabled together with the chip.
 */
@Composable
fun AppInputChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    dismissContentDescription: String = stringResource(R.string.stillswarm_remove),
) {
    InputChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        label = { Text(text = label) },
        leadingIcon = leadingIcon,
        trailingIcon =
            onDismiss?.let { dismiss ->
                {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = dismissContentDescription,
                        modifier = Modifier.clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = dismiss,
                        ),
                    )
                }
            },
    )
}
