package com.stillswarm.base.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.stillswarm.base.ui.Dimens

/**
 * Standard settings/list row. With [onClick] the whole row is a button-sized click target;
 * without it the row is a static surface. [trailingContent] is caller-owned (chevron, badge,
 * text, or a [AppSwitchRow] where a switch is needed).
 */
@Composable
fun AppListRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val clickAction = onClick
    val titleColor =
        if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
        }
    val summaryColor =
        if (enabled) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f)
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.listRowMinHeight)
                .then(
                    if (clickAction != null) {
                        Modifier.clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = { clickAction() },
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = Dimens.medium, vertical = Dimens.xsmall),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.medium),
        content = {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier.padding(vertical = Dimens.xsmall),
                    content = {
                        // Icons tinted from LocalContentColor follow the disabled state.
                        CompositionLocalProvider(LocalContentColor provides titleColor) {
                            leadingIcon()
                        }
                    },
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Dimens.xxsmall),
                content = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = titleColor,
                    )
                    if (summary != null) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = summaryColor,
                        )
                    }
                },
            )
            if (trailingContent != null) {
                Box(
                    modifier = Modifier.padding(vertical = Dimens.xsmall),
                    content = { trailingContent() },
                )
            }
        },
    )
}

/**
 * Whole-row switch target: exactly one toggleable node for accessibility (the [Switch] is
 * display-only). Apps own persistence and side effects.
 */
@Composable
fun AppSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val titleColor =
        if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
        }
    val summaryColor =
        if (enabled) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f)
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.listRowMinHeight)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = Dimens.medium, vertical = Dimens.xsmall),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.medium),
        content = {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier.padding(vertical = Dimens.xsmall),
                    content = {
                        CompositionLocalProvider(LocalContentColor provides titleColor) {
                            leadingIcon()
                        }
                    },
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Dimens.xxsmall),
                content = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = titleColor,
                    )
                    if (summary != null) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = summaryColor,
                        )
                    }
                },
            )
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
    )
}

/** Optional heading plus a grouped card surface for [AppListRow]s and other content. */
@Composable
fun AppListSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.xsmall),
        content = {
            if (title != null) {
                Text(
                    text = title,
                    modifier = Modifier.padding(horizontal = Dimens.medium).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                content = { Column(content = content) },
            )
        },
    )
}
