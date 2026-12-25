package com.stillswarm.base.ui.components

import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

/**
 * Exactly-one-selection segmented control. Requires 2..5 [options] and a [selectedIndex] within
 * range. The built-in checkmark is off by default to keep short labels compact; opt in with
 * [showCheckOnSelected].
 */
@Composable
fun AppSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showCheckOnSelected: Boolean = false,
) {
    require(options.size in 2..5) { "AppSegmentedControl supports 2 to 5 options." }
    require(selectedIndex in options.indices) {
        "selectedIndex $selectedIndex is outside 0..${options.lastIndex}."
    }
    SingleChoiceSegmentedButtonRow(
        modifier = modifier,
        content = {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    enabled = enabled,
                    icon = {
                        SegmentedButtonDefaults.Icon(
                            active = index == selectedIndex && showCheckOnSelected,
                        )
                    },
                    label = {
                        Text(
                            text = option,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        },
    )
}

/**
 * Zero-or-more-selections segmented control. Requires 2..5 [options] and every entry of
 * [checkedIndices] within range.
 */
@Composable
fun AppMultiSegmentedControl(
    options: List<String>,
    checkedIndices: Set<Int>,
    onCheckedChange: (index: Int, checked: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    require(options.size in 2..5) { "AppMultiSegmentedControl supports 2 to 5 options." }
    require(checkedIndices.all { it in options.indices }) {
        "checkedIndices contains an index outside 0..${options.lastIndex}."
    }
    MultiChoiceSegmentedButtonRow(
        modifier = modifier,
        content = {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    checked = index in checkedIndices,
                    onCheckedChange = { checked -> onCheckedChange(index, checked) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    enabled = enabled,
                    icon = {
                        SegmentedButtonDefaults.Icon(active = index in checkedIndices)
                    },
                    label = {
                        Text(
                            text = option,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        },
    )
}
