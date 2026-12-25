package com.stillswarm.base.navigation

/** App-owned routes implement this marker and are annotated with @Serializable in the app. */
interface Destination

/** Inject into feature ViewModels; no NavController or Activity reference is needed. */
interface Navigator {
    fun navigate(destination: Destination)

    fun back()

    fun replace(destination: Destination)

    fun resetTo(destination: Destination)

    /**
     * Switches to a top-level tab while every tab keeps its own back stack. Each tab root is
     * registered in the app's graph (flat top-level destinations or nested graphs); every other
     * tab's stack is saved and restored on the next switch.
     *
     * Pass `popToRootOnReselect = true` only when the clicked tab is already the active one
     * (e.g. derived from `rememberActiveTabIndex`): the tab's children are then popped back to
     * the tab root and discarded. Otherwise the tab is switched to, saving the currently visible
     * stack for later restoration.
     */
    fun switchTab(tab: Destination, popToRootOnReselect: Boolean = true)

    /**
     * Rebuilds root + target as one request, so latest-wins cannot drop half the operation.
     * When the destination lives inside a tab, pass that tab root as [tab]: the switch preserves
     * every other tab's saved stack and the target tab's history is replaced by root + target.
     */
    fun openDeepLink(root: Destination, destination: Destination, tab: Destination? = null)
}

sealed interface NavigationRequest {
    data class OpenDeepLink(
        val root: Destination,
        val destination: Destination,
        val tab: Destination? = null,
    ) : NavigationRequest

    data class Navigate(val destination: Destination) : NavigationRequest

    data object Back : NavigationRequest

    data class Replace(val destination: Destination) : NavigationRequest

    data class ResetTo(val destination: Destination) : NavigationRequest

    data class SwitchTab(val tab: Destination, val popToRootOnReselect: Boolean = true) :
        NavigationRequest
}
