package com.stillswarm.base.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.serializer
import com.stillswarm.base.feedback.sanitizeRouteForDiagnostics
import com.stillswarm.base.navigation.Destination
import com.stillswarm.base.navigation.NavigationCoordinator
import com.stillswarm.base.navigation.NavigationRequest

/**
 * Install once beside the app's NavHost, outside destination content. The NavHost owns restoration
 * and system Back. This handler executes feature requests.
 */
@Composable
fun NavigationHandler(coordinator: NavigationCoordinator, navController: NavHostController) {
    NavigationHandler(
        coordinator = coordinator,
        navController = navController,
        onRouteChanged = null,
    )
}

/**
 * Same as the two-argument overload, and additionally reports the sanitised current route (no query or
 * argument values) to [onRouteChanged], e.g. for feedback diagnostics.
 *
 * Tab requests assume the app registers one route per tab root ([Destination]) and that the graph's
 * start destination is the default tab root. Tab switching keeps every tab's own back stack:
 * switching saves the visible stack and restores the target tab's saved one.
 */
@Composable
fun NavigationHandler(
    coordinator: NavigationCoordinator,
    navController: NavHostController,
    onRouteChanged: ((String) -> Unit)?,
) {
    if (onRouteChanged != null) {
        LaunchedEffect(
            key1 = navController,
            block = {
                navController.currentBackStackEntryFlow.collect { entry ->
                    onRouteChanged(sanitizeRouteForDiagnostics(entry.destination.route))
                }
            },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(
        key1 = coordinator,
        key2 = navController,
        key3 = lifecycleOwner,
        block = {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                coordinator.requests.collect { request ->
                    when (request) {
                        is NavigationRequest.OpenDeepLink -> openDeepLink(navController, request)

                        is NavigationRequest.Navigate ->
                            navController.navigate(request.destination) { launchSingleTop = true }

                        NavigationRequest.Back -> {
                            if (navController.previousBackStackEntry != null) {
                                navController.popBackStack()
                            }
                        }

                        is NavigationRequest.Replace ->
                            navController.navigate(request.destination) {
                                navController.currentDestination?.let { current ->
                                    popUpTo(current.id) { inclusive = true }
                                }
                                launchSingleTop = true
                            }

                        is NavigationRequest.ResetTo ->
                            navController.navigate(request.destination) {
                                popUpTo(navController.graph.id) { inclusive = false }
                                launchSingleTop = true
                            }

                        is NavigationRequest.SwitchTab -> switchTab(navController, request)
                    }
                }
            }
        },
    )
}

/**
 * Tab switching. The tab root's back-stack entry decides the case:
 * - not on the stack: switch, saving the visible stack and restoring the target tab's saved one.
 * - on the stack and current: already there.
 * - on the stack below the current entry with `popToRootOnReselect`: pop to the tab root,
 *   discarding the children (reselection resets the tab). Callers must only pass true when the
 *   clicked tab is the active one.
 * - on the stack below the current entry without it: switch to the tab root while saving the
 *   stack above it, which belongs to the previously active tab. The start tab's root always
 *   stays on the stack, so switching back to it takes this branch and restores its saved
 *   children.
 */
private fun switchTab(navController: NavHostController, request: NavigationRequest.SwitchTab) {
    val tabRoute = request.tab.routeName()
    val tabEntry = tabEntryOf(navController, tabRoute)
    when {
        tabEntry == navController.currentBackStackEntry -> Unit
        tabEntry != null && request.popToRootOnReselect ->
            navController.popBackStack(route = tabRoute, inclusive = false)
        else ->
            navController.navigate(request.tab) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
    }
}

/**
 * Deep links. Without a [NavigationRequest.OpenDeepLink.tab] the legacy single-stack behavior
 * applies: everything is popped to the graph root and root + target are rebuilt. With a tab,
 * the target tab's flow is replaced by root + target and Back returns to the target tab root.
 * Tabs switched away from keep their saved stacks; the currently visible flow — including the
 * previously active tab's stack when the link targets the start tab — is replaced.
 */
private fun openDeepLink(
    navController: NavHostController,
    request: NavigationRequest.OpenDeepLink,
) {
    val tab = request.tab
    if (tab == null) {
        navController.navigate(request.root) {
            popUpTo(navController.graph.id) { inclusive = false }
            launchSingleTop = true
        }
        if (request.destination != request.root) {
            navController.navigate(request.destination) { launchSingleTop = true }
        }
        return
    }
    val tabRoute = tab.routeName()
    val tabEntry = tabEntryOf(navController, tabRoute)
    when {
        tabEntry == null -> {
            // Fully saved target tab: consume its saved stack first, then switch to a fresh
            // tab root while saving the currently visible stack.
            navController.clearBackStack(route = tabRoute)
            navController.navigate(tab) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
        tabEntry != navController.currentBackStackEntry ->
            // The target tab root is on the stack with entries above it: the target tab's own
            // children when it is the active tab, or the previously active tab's stack when the
            // target is the start tab. A deep link replaces that visible flow, so the entries
            // are discarded without saving them.
            navController.popBackStack(route = tabRoute, inclusive = false, saveState = false)
        else -> Unit
    }
    if (request.destination != tab) {
        navController.navigate(request.destination) { launchSingleTop = true }
    }
}

/** The route string Navigation uses for this destination; tab roots must be @Serializable objects. */
@OptIn(InternalSerializationApi::class)
internal fun Destination.routeName(): String =
    this::class.serializer().descriptor.serialName

/** Null when the tab root is not on the back stack (it is switched away or not yet visited). */
private fun tabEntryOf(navController: NavHostController, tabRoute: String) =
    runCatching { navController.getBackStackEntry(tabRoute) }.getOrNull()
