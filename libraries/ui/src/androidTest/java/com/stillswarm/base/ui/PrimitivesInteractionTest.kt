package com.stillswarm.base.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stillswarm.base.ui.components.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrimitivesInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun bottomBarSelectsItemsAndDisabledItemsNeverClick() {
        var selected by mutableIntStateOf(0)
        var calls = 0
        compose.setContent {
            StillswarmTheme {
                AppBottomBar(
                    items =
                        listOf(
                            AppBottomBarItem(
                                label = "Home",
                                onClick = { selected = 0 },
                                icon = { Icon(imageVector = Icons.Rounded.Star, contentDescription = null) },
                                testTag = "bar_home",
                            ),
                            AppBottomBarItem(
                                label = "Disabled",
                                onClick = { calls++ },
                                enabled = false,
                                icon = { Icon(imageVector = Icons.Rounded.Star, contentDescription = null) },
                                testTag = "bar_disabled",
                            ),
                        ),
                    selectedIndex = selected,
                )
            }
        }
        compose.onNodeWithTag(testTag = "bar_disabled").performClick()
        compose.onNodeWithTag(testTag = "bar_home").performClick()
        compose.runOnIdle { assertEquals(0, calls) }
    }

    @Test
    fun clearableTextFieldClearsAndHidesTheClearButtonWhenEmpty() {
        val value = mutableStateOf("draft")
        compose.setContent {
            StillswarmTheme {
                AppTextField(
                    value = value.value,
                    onValueChange = { value.value = it },
                    label = "Note",
                    clearable = true,
                    clearContentDescription = "Clear note",
                    singleLine = true,
                )
            }
        }
        compose.onNodeWithContentDescription("Clear note").performClick()
        compose.runOnIdle { assertEquals("", value.value) }
        compose.onNodeWithContentDescription("Clear note").assertDoesNotExist()
    }

    @Test
    fun errorTextReplacesSupportingText() {
        compose.setContent {
            StillswarmTheme {
                Column {
                    AppTextField(
                        value = "",
                        onValueChange = {},
                        modifier = Modifier.fillMaxWidth(),
                        label = "Quantity",
                        errorText = "Enter a whole number",
                    )
                }
            }
        }
        compose.onNodeWithText("Enter a whole number").assertIsDisplayed()
    }

    @Test
    fun segmentedControlsSwitchSingleAndMultiSelection() {
        var single by mutableIntStateOf(1)
        var checked by mutableStateOf(setOf(0))
        compose.setContent {
            StillswarmTheme {
                Column {
                    AppSegmentedControl(
                        options = listOf("List", "Grid", "Map"),
                        selectedIndex = single,
                        onSelect = { single = it },
                    )
                    AppMultiSegmentedControl(
                        options = listOf("Mon", "Tue", "Wed"),
                        checkedIndices = checked,
                        onCheckedChange = { index, isChecked ->
                            checked = if (isChecked) checked + index else checked - index
                        },
                    )
                }
            }
        }
        compose.onNodeWithText("Map").performClick()
        compose.runOnIdle { assertEquals(2, single) }
        compose.onNodeWithText("Tue").performClick()
        compose.runOnIdle { assertEquals(setOf(0, 1), checked) }
    }

    @Test
    fun filterChipTogglesAndInputChipDismissCallsBack() {
        var selected by mutableStateOf(false)
        var dismissed = 0
        compose.setContent {
            StillswarmTheme {
                Column {
                    AppFilterChip(
                        label = "Work",
                        selected = selected,
                        onClick = { selected = !selected },
                    )
                    AppInputChip(
                        label = "urgent",
                        selected = true,
                        onClick = {},
                        onDismiss = { dismissed++ },
                        dismissContentDescription = "Remove tag",
                    )
                }
            }
        }
        compose.onNodeWithText("Work").performClick()
        compose.runOnIdle { assertTrue(selected) }
        compose.onNodeWithContentDescription("Remove tag").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun switchRowHasOneToggleTargetAndDisabledRowsDoNotAct() {
        val checked = mutableStateOf(false)
        var calls = 0
        compose.setContent {
            StillswarmTheme {
                Column {
                    AppSwitchRow(
                        title = "Dark theme",
                        summary = "Follow system",
                        checked = checked.value,
                        onCheckedChange = { checked.value = it },
                    )
                    AppListRow(
                        title = "Unavailable",
                        summary = null,
                        onClick = { calls++ },
                        enabled = false,
                    )
                }
            }
        }
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.onNodeWithText("Dark theme").performClick()
        compose.runOnIdle { assertTrue(checked.value) }
        compose.onNodeWithText("Unavailable").performClick()
        compose.runOnIdle { assertEquals(0, calls) }
    }

    @Test
    fun errorStateRetryLoadingBlocksTapsWhileTitleStaysVisible() {
        var retries = 0
        val state = mutableStateOf(ButtonState.Enabled)
        compose.setContent {
            StillswarmTheme {
                AppErrorState(
                    title = "Couldn't load",
                    message = "Check your connection.",
                    modifier = Modifier.fillMaxWidth(),
                    action = AppStatusAction(
                        text = "Retry",
                        onClick = { retries++ },
                    ),
                    actionState = state.value,
                )
            }
        }
        compose.onNodeWithText("Couldn't load").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state.value = ButtonState.Loading
        }
        compose.onNodeWithText("Retry").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun emptyStateShowsOptionalActionOnly() {
        compose.setContent {
            StillswarmTheme {
                AppEmptyState(
                    title = "No entries yet",
                    message = "Items you add will appear here.",
                    modifier = Modifier.fillMaxWidth(),
                    action = AppStatusAction(text = "Add entry", onClick = {}),
                )
            }
        }
        compose.onNodeWithText("No entries yet").assertIsDisplayed()
        compose.onNodeWithText("Add entry").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear note").assertDoesNotExist()
    }
}
