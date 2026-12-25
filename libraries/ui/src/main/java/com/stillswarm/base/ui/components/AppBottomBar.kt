package com.stillswarm.base.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.stillswarm.base.ui.Dimens

/** Dot for unsurfaced content, or a count. A [Count] of 0 renders as a plain dot. */
sealed interface AppBottomBarBadge {
    data object Dot : AppBottomBarBadge

    data class Count(val value: Int) : AppBottomBarBadge
}

/**
 * One tab in [AppBottomBar]. [icon] is required; [selectedIcon] is optional and falls back to
 * [icon] when null, matching stock navigation bar behavior. Icons should be decorative: the
 * surrounding item supplies the label for accessibility. [testTag] marks the whole item for
 * UI tests.
 */
class AppBottomBarItem(
    val label: String,
    val onClick: () -> Unit,
    val icon: @Composable () -> Unit,
    val enabled: Boolean = true,
    val selectedIcon: (@Composable () -> Unit)? = null,
    val badge: AppBottomBarBadge? = null,
    val testTag: String? = null,
)

/**
 * Standard bottom bar for top-level destinations. Requires 2..5 [items] and a [selectedIndex]
 * within range; callers derive the selection from their own navigation state. No navigation
 * dependency: the app owns tab switching.
 */
@Composable
fun AppBottomBar(
    items: List<AppBottomBarItem>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    border: BorderStroke? = null,
) {
    require(items.size in 2..5) { "AppBottomBar supports 2 to 5 items, got ${items.size}." }
    require(selectedIndex in items.indices) {
        "selectedIndex $selectedIndex is outside 0..${items.lastIndex}."
    }
    Surface(
        modifier = modifier,
        shape = shape,
        border = border,
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                content = {
                    items.forEachIndexed { index, item ->
                        val selected = index == selectedIndex
                        NavigationBarItem(
                            selected = selected,
                            onClick = item.onClick,
                            enabled = item.enabled,
                            modifier = item.testTag?.let { tag -> Modifier.testTag(tag) } ?: Modifier,
                            icon = { BottomBarIcon(item = item, selected = selected) },
                            label = {
                                Text(
                                    text = item.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                },
            )
        },
    )
}

@Composable
private fun BottomBarIcon(item: AppBottomBarItem, selected: Boolean) {
    val icon: @Composable () -> Unit = {
        if (selected && item.selectedIcon != null) item.selectedIcon() else item.icon()
    }
    Box(
        modifier = Modifier.size(Dimens.barIconSize),
        contentAlignment = Alignment.Center,
        content = {
            when (val badge = item.badge) {
                null -> icon()
                is AppBottomBarBadge.Dot -> BadgedBox(
                    badge = { Badge(content = {}) },
                    content = { icon() },
                )
                is AppBottomBarBadge.Count -> BadgedBox(
                    badge = { Badge(content = { Text(text = badge.value.toString()) }) },
                    content = { icon() },
                )
            }
        },
    )
}
