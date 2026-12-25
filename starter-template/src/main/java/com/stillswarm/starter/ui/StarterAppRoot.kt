package com.stillswarm.starter.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.shell.NavigationHandler
import com.stillswarm.base.shell.feedback.FeedbackHost
import com.stillswarm.base.shell.growth.GrowthHost
import com.stillswarm.base.ui.StillswarmTheme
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
                                            HomeScreen(viewModel = homeViewModel)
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
                                            PremiumScreen(viewModel = premiumViewModel)
                                        },
                                    )
                                    composable<SettingsDestination>(
                                        content = {
                                            StarterSettingsScreen(
                                                viewModel = settingsViewModel,
                                                billingConfigured = container.playBilling != null,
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
