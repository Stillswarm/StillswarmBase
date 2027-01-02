package com.stillswarm.base.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.stillswarm.base.ui.components.AppPickerField
import com.stillswarm.base.ui.components.AppTimePickerDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PickerFieldTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun fieldIsOneActionAndSwitchingModesPreservesTime() {
        var result = -1
        compose.setContent {
            StillswarmTheme {
                var open by remember { mutableStateOf(false) }
                AppPickerField(
                    label = "Time",
                    value = "09:30",
                    icon = Icons.Rounded.Edit,
                ) { open = true }
                if (open) {
                    AppTimePickerDialog(
                        title = "Set time",
                        hour = 9,
                        minute = 30,
                        onDismiss = { open = false },
                    ) { hour, minute ->
                        result = hour * 60 + minute
                        open = false
                    }
                }
            }
        }
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("Time").performTouchInput { click() }
        compose.onNodeWithContentDescription("Type time").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Use clock").performScrollTo().performClick()
        compose.onNodeWithText("OK").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(570, result) }
    }
}
