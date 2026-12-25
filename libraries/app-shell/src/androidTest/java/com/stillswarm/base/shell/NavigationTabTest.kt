package com.stillswarm.base.shell

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stillswarm.base.navigation.Destination
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.ui.StillswarmBaseTheme
import kotlinx.serialization.Serializable
import org.junit.Rule
import org.junit.Test

@Serializable private data object TabHome : Destination

@Serializable private data object TabHomeChild : Destination

@Serializable private data object TabOther : Destination

@Serializable private data object TabOtherChild : Destination

/** Drives the handler against a real NavHost with flat top-level tabs. */
class NavigationTabTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var coordinator: NavigationCoordinator

    @Composable
    private fun content() {
        val navController = rememberNavController()
        coordinator = NavigationCoordinator()
        NavigationHandler(
            coordinator = coordinator,
            navController = navController,
        )
        StillswarmBaseTheme {
            Scaffold(
                content = { insets ->
                    NavHost(
                        navController = navController,
                        startDestination = TabHome,
                        modifier = Modifier.fillMaxSize().padding(insets),
                        builder = {
                            composable<TabHome>(
                                content = { TabScreen(tag = "home", label = "Tab home") },
                            )
                            composable<TabHomeChild>(
                                content = { TabScreen(tag = "home_child", label = "Home child") },
                            )
                            composable<TabOther>(
                                content = { TabScreen(tag = "other", label = "Tab other") },
                            )
                            composable<TabOtherChild>(
                                content = { TabScreen(tag = "other_child", label = "Other child") },
                            )
                        },
                    )
                },
            )
        }
    }

    @Composable
    private fun TabScreen(tag: String, label: String) {
        Text(
            text = label,
            modifier = Modifier.testTag(tag),
            style = MaterialTheme.typography.titleLarge,
        )
    }

    /** One request per idle gap: the conflated channel keeps only the latest pending request. */
    private fun runRequest(tag: String, label: String, action: () -> Unit) {
        compose.runOnIdle(action = action)
        compose.onNodeWithTag(testTag = tag).assertIsDisplayed()
        compose.onNodeWithText(text = label).assertIsDisplayed()
    }

    @Test
    fun switchingTabsSavesAndRestoresEachTabStack() {
        compose.setContent { content() }
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        runRequest(tag = "home_child", label = "Home child") {
            coordinator.navigate(TabHomeChild)
        }
        runRequest(tag = "other", label = "Tab other") {
            coordinator.switchTab(tab = TabOther, popToRootOnReselect = false)
        }
        runRequest(tag = "other_child", label = "Other child") {
            coordinator.navigate(TabOtherChild)
        }
        runRequest(tag = "home_child", label = "Home child") {
            coordinator.switchTab(tab = TabHome, popToRootOnReselect = false)
        }
    }

    @Test
    fun reselectingTheActiveTabPopsToItsRootAndDiscardsChildren() {
        compose.setContent { content() }
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        runRequest(tag = "home_child", label = "Home child") {
            coordinator.navigate(TabHomeChild)
        }
        runRequest(tag = "home", label = "Tab home") {
            coordinator.switchTab(tab = TabHome, popToRootOnReselect = true)
        }
        // The discarded child must not resurrect after switching away and back.
        runRequest(tag = "other", label = "Tab other") {
            coordinator.switchTab(tab = TabOther, popToRootOnReselect = false)
        }
        runRequest(tag = "home", label = "Tab home") {
            coordinator.switchTab(tab = TabHome, popToRootOnReselect = false)
        }
    }

    @Test
    fun deepLinkIntoDefaultTabPreservesOtherTabStacks() {
        compose.setContent { content() }
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        runRequest(tag = "other_child", label = "Other child") {
            coordinator.switchTab(tab = TabOther, popToRootOnReselect = false)
        }
        runRequest(tag = "other_child", label = "Other child") {
            coordinator.navigate(TabOtherChild)
        }
        runRequest(tag = "home_child", label = "Home child") {
            coordinator.openDeepLink(
                root = TabHome,
                destination = TabHomeChild,
                tab = TabHome,
            )
        }
        // The other tab's stack, including its child, survives the deep link.
        runRequest(tag = "other_child", label = "Other child") {
            coordinator.switchTab(tab = TabOther, popToRootOnReselect = false)
        }
    }

    @Test
    fun deepLinkIntoNonDefaultTabReturnsBackToTheTabRoot() {
        compose.setContent { content() }
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        runRequest(tag = "other_child", label = "Other child") {
            coordinator.openDeepLink(root = TabHome, destination = TabOtherChild, tab = TabOther)
        }
        compose.runOnIdle(action = { coordinator.back() })
        compose.onNodeWithTag(testTag = "other").assertIsDisplayed()
        compose.runOnIdle(action = { coordinator.back() })
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
    }

    @Test
    fun backIsSafeAtTabRoot() {
        compose.setContent { content() }
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        compose.runOnIdle(action = { coordinator.back() })
        compose.onNodeWithTag(testTag = "home").assertIsDisplayed()
        compose.onNodeWithText(text = "Home child").assertDoesNotExist()
    }
}
