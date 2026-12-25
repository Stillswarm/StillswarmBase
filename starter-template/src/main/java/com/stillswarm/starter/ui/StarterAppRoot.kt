package com.stillswarm.starter.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.shell.NavigationHandler
import com.stillswarm.base.shell.feedback.FeedbackHost
import com.stillswarm.base.shell.growth.GrowthHost
import com.stillswarm.base.shell.rememberActiveTabIndex
import com.stillswarm.base.ui.StillswarmTheme
import com.stillswarm.base.ui.components.AppBottomBar
import com.stillswarm.base.ui.components.AppBottomBarItem
import com.stillswarm.starter.R
import com.stillswarm.starter.data.ThemePreference
import com.stillswarm.starter.di.AppContainer
import com.stillswarm.starter.navigation.AboutDestination
import com.stillswarm.starter.navigation.HomeDestination
import com.stillswarm.starter.navigation.PremiumDestination
import com.stillswarm.starter.navigation.SettingsDestination
import com.stillswarm.starter.ui.about.StarterAboutScreen
import com.stillswarm.starter.ui.home.HomeScreen
import com.stillswarm.starter.ui.home.HomeViewModel
import com.stillswarm.starter.ui.premium.PremiumScreen
import com.stillswarm.starter.ui.premium.PremiumViewModel
import com.stillswarm.starter.ui.settings.SettingsViewModel
import com.stillswarm.starter.ui.settings.StarterSettingsScreen
import kotlinx.coroutines.launch

/** Flat top-level destinations; each keeps its own back stack. */
private val starterTabs = listOf(HomeDestination, PremiumDestination, SettingsDestination)

@Composable
fun StarterAppRoot(
    container: AppContainer,
    coordinator: NavigationCoordinator,
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    NavigationHandler(
        coordinator = coordinator,
        navController = navController,
        onRouteChanged = container::onRouteChanged,
    )

    val settingsViewModel = viewModel(
        initializer = {
            SettingsViewModel(
                repository = container.preferencesRepository,
                telemetry = container.telemetry,
                billing = container.billing,
                navigator = coordinator,
            )
        },
    )
    val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()
    val darkTheme = when (preferences?.theme ?: ThemePreference.SYSTEM) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val activeTab = rememberActiveTabIndex(
        navController = navController,
        tabs = starterTabs,
    )
    val bottomBar: @Composable () -> Unit = {
        StarterBottomBar(
            activeTab = activeTab,
            coordinator = coordinator,
        )
    }

    StillswarmTheme(
        darkTheme = darkTheme,
        content = {
            FeedbackHost(
                session = container.feedbackSession,
                onFeedbackOpened = {
                    scope.launch { container.reviewSession.recordFeedbackOpened() }
                },
                content = {
                    GrowthHost(
                        updateGateSession = container.updateGateSession,
                        reviewSession = container.reviewSession,
                        reviewLauncher = container.reviewLauncher,
                        storeListingOpener = container.storeListingOpener,
                        content = {
                            NavHost(
                                navController = navController,
                                startDestination = HomeDestination,
                                enterTransition = { EnterTransition.None },
                                exitTransition = { ExitTransition.None },
                                popEnterTransition = { EnterTransition.None },
                                popExitTransition = { ExitTransition.None },
                                builder = {
                                    composable<HomeDestination>(
                                        content = {
                                            val homeViewModel = viewModel(
                                                initializer = {
                                                    HomeViewModel(
                                                        configSession = container.configSession,
                                                        billing = container.billing,
                                                        billingProductId = container.billingProductId,
                                                        telemetry = container.telemetry,
                                                        navigator = coordinator,
                                                    )
                                                },
                                            )
                                            HomeScreen(
                                                viewModel = homeViewModel,
                                                bottomBar = bottomBar,
                                            )
                                        },
                                    )
                                    composable<PremiumDestination>(
                                        content = {
                                            val premiumViewModel = viewModel(
                                                initializer = {
                                                    PremiumViewModel(
                                                        playBilling = container.playBilling,
                                                        productId = container.billingProductId,
                                                        setupError = container.billingSetupMessage,
                                                        navigator = coordinator,
                                                    )
                                                },
                                            )
                                            PremiumScreen(
                                                viewModel = premiumViewModel,
                                                bottomBar = bottomBar,
                                            )
                                        },
                                    )
                                    composable<SettingsDestination>(
                                        content = {
                                            StarterSettingsScreen(
                                                viewModel = settingsViewModel,
                                                billingConfigured = container.playBilling != null,
                                                bottomBar = bottomBar,
                                            )
                                        },
                                    )
                                    composable<AboutDestination>(
                                        content = {
                                            StarterAboutScreen(onBack = coordinator::back)
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        },
    )
}

@Composable
private fun StarterBottomBar(
    activeTab: Int,
    coordinator: NavigationCoordinator,
) {
    AppBottomBar(
        items =
            listOf(
                AppBottomBarItem(
                    label = stringResource(R.string.tab_home),
                    onClick = {
                        coordinator.switchTab(
                            tab = HomeDestination,
                            popToRootOnReselect = activeTab == 0,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = null,
                        )
                    },
                    testTag = "tab_home",
                ),
                AppBottomBarItem(
                    label = stringResource(R.string.tab_premium),
                    onClick = {
                        coordinator.switchTab(
                            tab = PremiumDestination,
                            popToRootOnReselect = activeTab == 1,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                        )
                    },
                    testTag = "tab_premium",
                ),
                AppBottomBarItem(
                    label = stringResource(R.string.tab_settings),
                    onClick = {
                        coordinator.switchTab(
                            tab = SettingsDestination,
                            popToRootOnReselect = activeTab == 2,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                        )
                    },
                    testTag = "tab_settings",
                ),
            ),
        selectedIndex = activeTab,
    )
}
