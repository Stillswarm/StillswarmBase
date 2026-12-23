package com.stillswarm.starter

import com.stillswarm.base.navigation.DeepLinkResult
import com.stillswarm.starter.navigation.AboutDestination
import com.stillswarm.starter.navigation.HomeDestination
import com.stillswarm.starter.navigation.PremiumDestination
import com.stillswarm.starter.navigation.SettingsDestination
import com.stillswarm.starter.navigation.createAppDeepLinkResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDeepLinksTest {
    private val resolver = createAppDeepLinkResolver(scheme = "stillswarm-starter")

    @Test
    fun resolvesKnownRoutes() {
        assertEquals(DeepLinkResult.Resolved(HomeDestination), resolver.resolve("stillswarm-starter://app/home"))
        assertEquals(DeepLinkResult.Resolved(PremiumDestination), resolver.resolve("stillswarm-starter://app/premium"))
        assertEquals(DeepLinkResult.Resolved(SettingsDestination), resolver.resolve("stillswarm-starter://app/settings"))
        assertEquals(DeepLinkResult.Resolved(AboutDestination), resolver.resolve("stillswarm-starter://app/about"))
    }

    @Test
    fun rejectsQueryParameters() {
        val result = resolver.resolve("stillswarm-starter://app/home?token=abc")
        assertTrue(result is DeepLinkResult.Invalid)
    }

    @Test
    fun rejectsUnknownOriginsAndPaths() {
        assertTrue(resolver.resolve("https://evil.example/home") is DeepLinkResult.Unsupported)
        assertEquals(DeepLinkResult.Unsupported, resolver.resolve("stillswarm-starter://app/unknown"))
    }
}
