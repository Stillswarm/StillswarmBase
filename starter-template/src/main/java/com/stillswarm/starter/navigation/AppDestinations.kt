package com.stillswarm.starter.navigation

import com.stillswarm.base.navigation.DeepLinkOrigin
import com.stillswarm.base.navigation.DeepLinkResult
import com.stillswarm.base.navigation.Destination
import com.stillswarm.base.navigation.ValidatingDeepLinkResolver
import kotlinx.serialization.Serializable

@Serializable
data object HomeDestination : Destination

@Serializable
data object PremiumDestination : Destination

@Serializable
data object SettingsDestination : Destination

@Serializable
data object AboutDestination : Destination

fun createAppDeepLinkResolver(scheme: String): ValidatingDeepLinkResolver =
    ValidatingDeepLinkResolver(
        origins = setOf(
            DeepLinkOrigin(
                scheme = scheme,
                host = "app",
            ),
        ),
        resolveRoute = { uri ->
            val path = uri.rawPath.orEmpty()
            when {
                uri.rawQuery != null -> DeepLinkResult.Invalid("Query parameters are not supported")
                path == "/home" -> DeepLinkResult.Resolved(destination = HomeDestination, tab = HomeDestination)
                path == "/premium" ->
                    DeepLinkResult.Resolved(destination = PremiumDestination, tab = PremiumDestination)
                path == "/settings" ->
                    DeepLinkResult.Resolved(destination = SettingsDestination, tab = SettingsDestination)
                path == "/about" ->
                    // About is pushed inside the settings tab.
                    DeepLinkResult.Resolved(destination = AboutDestination, tab = SettingsDestination)
                else -> DeepLinkResult.Unsupported
            }
        },
    )
