package com.example.stillswarmbase

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.espresso.Espresso.pressBack
import org.junit.Rule
import org.junit.Test

class MultiTabDemoTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun bottomBarSwitchesTabsAndKeepsEachTabStack() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(text = "Component gallery").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(testTag = "tab_storage").performClick()
        compose.onNodeWithText(text = "Room demo").assertIsDisplayed()
        compose.onNodeWithTag(testTag = "tab_gallery").performClick()
        compose.onNodeWithText(text = "Component gallery").assertIsDisplayed()
        // Push a child inside the gallery tab, then leave and return: the child is restored.
        compose.onNodeWithText(text = "Try navigation").performClick()
        compose.onNodeWithText(text = "Entry: sample-entry").assertIsDisplayed()
        compose.onNodeWithTag(testTag = "tab_settings").performClick()
        compose.onNodeWithText(text = "Appearance").assertIsDisplayed()
        compose.onNodeWithTag(testTag = "tab_gallery").performClick()
        compose.onNodeWithText(text = "Entry: sample-entry").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText(text = "Component gallery").assertIsDisplayed()
    }

    @Test
    fun reselectingTheActiveSettingsTabPopsToItsRoot() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(text = "Component gallery").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(testTag = "tab_settings").performClick()
        compose.onNodeWithText(text = "Appearance").assertIsDisplayed()
        compose.onNodeWithText(text = "About").performScrollTo().performClick()
        compose.onNodeWithContentDescription(label = "Back").assertIsDisplayed()
        // Reselect discards the pushed About screen and returns to the tab root.
        compose.onNodeWithTag(testTag = "tab_settings").performClick()
        compose.onNodeWithText(text = "Appearance").assertIsDisplayed()
        compose.onNodeWithContentDescription(label = "Back").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText(text = "Component gallery").assertIsDisplayed()
    }
}
