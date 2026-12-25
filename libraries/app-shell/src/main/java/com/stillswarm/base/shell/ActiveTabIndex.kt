package com.stillswarm.base.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import com.stillswarm.base.navigation.Destination

/**
 * Tracks which tab is active for bottom-bar selection and reselection decisions. The index is
 * updated whenever a tab root becomes the current destination and is kept otherwise, so entries
 * pushed inside a tab stay highlighted for that tab.
 *
 * After process death the restoration of a mid-tab entry keeps the default index (0) until a tab
 * root is reached again. Callers pass the same [Destination] instances they register as tab roots.
 */
@Composable
public fun rememberActiveTabIndex(
    navController: NavHostController,
    tabs: List<Destination>,
): Int {
    val tabRoutes = remember(tabs) { tabs.map { tab -> tab.routeName() } }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(
        key1 = navController,
        key2 = tabRoutes,
        block = {
            navController.currentBackStackEntryFlow.collect { entry ->
                val route = entry.destination.route
                tabRoutes.forEachIndexed { tabIndex, tabRoute ->
                    if (route != null && route == tabRoute) {
                        index = tabIndex
                    }
                }
            }
        },
    )
    return index
}
