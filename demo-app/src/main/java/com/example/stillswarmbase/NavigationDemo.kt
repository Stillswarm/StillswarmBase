package com.example.stillswarmbase

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.stillswarmbase.room.RoomDemoScreen
import com.stillswarm.base.navigation.Destination
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.navigation.Navigator
import com.stillswarm.base.shell.NavigationHandler
import com.stillswarm.base.shell.StillswarmAppShell
import com.stillswarm.base.shell.feedback.FeedbackHost
import com.stillswarm.base.shell.pages.AboutScreen
import com.stillswarm.base.shell.rememberActiveTabIndex
import com.stillswarm.base.storage.defaultPreferenceStore
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.StillswarmBaseTheme
import com.stillswarm.base.ui.StillswarmTheme
import com.stillswarm.base.ui.components.AppBottomBar
import com.stillswarm.base.ui.components.AppBottomBarBadge
import com.stillswarm.base.ui.components.AppBottomBarItem
import com.stillswarm.base.ui.components.AppTopBar
import com.stillswarm.base.ui.components.InlineButton
import kotlinx.serialization.Serializable

@Serializable internal data object SettingsPage : Destination

@Serializable internal data object AboutPage : Destination

@Serializable internal data object Gallery : Destination

@Serializable internal data object RoomDemo : Destination

@Serializable internal data object ConfigDemo : Destination

@Serializable internal data object PlayBillingDemo : Destination

@Serializable internal data object BillingDemo : Destination

@Serializable internal data object TelemetryDemo : Destination

@Serializable internal data class NavigationDetails(val entryId: String) : Destination

internal class NavigationDemoViewModel(private val navigator: Navigator) : ViewModel() {
    fun openEntry() = navigator.navigate(NavigationDetails(entryId = "sample-entry"))

    fun openRoomTab(popToRootOnReselect: Boolean) =
        navigator.switchTab(tab = RoomDemo, popToRootOnReselect = popToRootOnReselect)

    fun openSettingsTab(popToRootOnReselect: Boolean) =
        navigator.switchTab(tab = SettingsPage, popToRootOnReselect = popToRootOnReselect)

    fun openConfig() = navigator.navigate(ConfigDemo)

    fun openTelemetry() = navigator.navigate(TelemetryDemo)

    fun back() = navigator.back()

    fun replaceEntry() = navigator.replace(NavigationDetails(entryId = "replacement-entry"))

    fun reset() = navigator.resetTo(Gallery)
}

/** The three tab roots registered as flat top-level destinations. */
internal val demoTabs = listOf(Gallery, RoomDemo, SettingsPage)

@Composable
internal fun DemoBottomBar(activeTab: Int, coordinator: NavigationCoordinator) {
    AppBottomBar(
        items =
            listOf(
                AppBottomBarItem(
                    label = "Gallery",
                    onClick = {
                        coordinator.switchTab(
                            tab = Gallery,
                            popToRootOnReselect = activeTab == 0,
                        )
                    },
                    icon = { DemoBarIcon(imageVector = Icons.Rounded.Home) },
                    testTag = "tab_gallery",
                ),
                AppBottomBarItem(
                    label = "Storage",
                    onClick = {
                        coordinator.switchTab(
                            tab = RoomDemo,
                            popToRootOnReselect = activeTab == 1,
                        )
                    },
                    icon = { DemoBarIcon(imageVector = Icons.Rounded.List) },
                    badge = AppBottomBarBadge.Dot,
                    testTag = "tab_storage",
                ),
                AppBottomBarItem(
                    label = "Settings",
                    onClick = {
                        coordinator.switchTab(
                            tab = SettingsPage,
                            popToRootOnReselect = activeTab == 2,
                        )
                    },
                    icon = { DemoBarIcon(imageVector = Icons.Rounded.Settings) },
                    testTag = "tab_settings",
                ),
            ),
        selectedIndex = activeTab,
    )
}

@Composable
private fun DemoBarIcon(imageVector: androidx.compose.ui.graphics.vector.ImageVector) =
    Icon(imageVector = imageVector, contentDescription = null)

@Composable
internal fun NavigationDemo(coordinator: NavigationCoordinator) {
    val controller = rememberNavController()
    val context = LocalContext.current.applicationContext
    val demoApp = context as? DemoApplication
    NavigationHandler(
        coordinator = coordinator,
        navController = controller,
        onRouteChanged = { route -> demoApp?.currentRoute = route },
    )
    val settingsModel = viewModel(initializer = {
        DemoSettingsViewModel(DemoSettingsRepository(defaultPreferenceStore(context)))
    })
    val settings by settingsModel.settings.collectAsStateWithLifecycle()
    val activeTab = rememberActiveTabIndex(navController = controller, tabs = demoTabs)
    val bottomBar: @Composable () -> Unit = {
        DemoBottomBar(activeTab = activeTab, coordinator = coordinator)
    }
    StillswarmTheme(darkTheme = settings?.dark ?: androidx.compose.foundation.isSystemInDarkTheme()) {
        val session = demoApp?.feedbackSession
        val hostContent: @Composable () -> Unit = {
            NavHost(
                navController = controller,
                startDestination = Gallery,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
                builder = {
                    composable<Gallery>(
                        content = {
                            val model = viewModel(initializer = { NavigationDemoViewModel(coordinator) })
                            PersistentComponentDemo(
                                onOpenNavigationDemo = model::openEntry,
                                onOpenRoomDemo = { model.openRoomTab(popToRootOnReselect = activeTab == 1) },
                                onOpenConfigDemo = model::openConfig,
                                onOpenTelemetryDemo = model::openTelemetry,
                                onOpenBillingDemo = { coordinator.navigate(BillingDemo) },
                                onOpenSettings = { model.openSettingsTab(popToRootOnReselect = activeTab == 2) },
                                onOpenAbout = { coordinator.navigate(AboutPage) },
                                model = settingsModel,
                                bottomBar = bottomBar,
                            )
                        },
                    )
                    composable<SettingsPage>(
                        content = {
                            DemoSettingsPage(
                                model = settingsModel,
                                onBack = coordinator::back,
                                onAbout = { coordinator.navigate(AboutPage) },
                                bottomBar = bottomBar,
                            )
                        },
                    )
                    composable<AboutPage>(
                        content = {
                            AboutScreen(
                                appName = "Stillswarm Base",
                                versionLabel = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                description =
                                    "Reusable Android foundations. Manrope headings, Inter body text, " +
                                        "and simple components with dynamic colours off.",
                                onBack = coordinator::back,
                            )
                        },
                    )
                    composable<PlayBillingDemo>(
                        content = { PlayBillingDemoScreen(onBack = coordinator::back) },
                    )
                    composable<BillingDemo>(
                        content = {
                            BillingDemoScreen(
                                onBack = coordinator::back,
                                onPlayBilling = { coordinator.navigate(PlayBillingDemo) },
                            )
                        },
                    )
                    composable<TelemetryDemo>(
                        content = { TelemetryDemoScreen(onBack = coordinator::back) },
                    )
                    composable<ConfigDemo>(
                        content = { ConfigDemoScreen(onBack = coordinator::back) },
                    )
                    composable<RoomDemo>(
                        content = { RoomDemoScreen(onBack = coordinator::back, bottomBar = bottomBar) },
                    )
                    composable<NavigationDetails>(
                        content = { entry ->
                            val route = entry.toRoute<NavigationDetails>()
                            val model = viewModel(initializer = { NavigationDemoViewModel(coordinator) })
                            StillswarmBaseTheme {
                                StillswarmAppShell(
                                    topBar = { AppTopBar(title = "Navigation demo") },
                                    content = { padding ->
                                        Column(
                                            modifier = Modifier.padding(padding).padding(Dimens.medium),
                                            verticalArrangement = Arrangement.spacedBy(Dimens.medium),
                                            content = {
                                                Text(text = "Entry: ${route.entryId}")
                                                Text(text = "These actions are sent by a ViewModel.")
                                                InlineButton(
                                                    text = "Back",
                                                    onClick = model::back,
                                                )
                                                InlineButton(
                                                    text = "Replace this screen",
                                                    onClick = model::replaceEntry,
                                                )
                                                InlineButton(
                                                    text = "Reset to gallery",
                                                    onClick = model::reset,
                                                )
                                            },
                                        )
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
        if (session != null) {
            FeedbackHost(
                session = session,
                content = hostContent,
            )
        } else {
            hostContent()
        }
    }
}
