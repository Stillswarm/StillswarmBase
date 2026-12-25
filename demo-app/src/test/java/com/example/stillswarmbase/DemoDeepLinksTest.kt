package com.example.stillswarmbase

import com.stillswarm.base.navigation.DeepLinkResult
import org.junit.Assert.*
import org.junit.Test

class DemoDeepLinksTest {
    @Test
    fun resolvesEachDemoRouteWithItsTab() {
        assertEquals(
            DeepLinkResult.Resolved(destination = Gallery, tab = Gallery),
            demoDeepLinkResolver.resolve("stillswarm-demo://app/gallery"),
        )
        assertEquals(
            DeepLinkResult.Resolved(destination = RoomDemo, tab = RoomDemo),
            demoDeepLinkResolver.resolve("stillswarm-demo://app/room"),
        )
        assertEquals(
            DeepLinkResult.Resolved(destination = SettingsPage, tab = SettingsPage),
            demoDeepLinkResolver.resolve("stillswarm-demo://app/settings"),
        )
        assertEquals(
            DeepLinkResult.Resolved(
                destination = NavigationDetails("sample-entry"),
                tab = Gallery,
            ),
            demoDeepLinkResolver.resolve("stillswarm-demo://app/entry/sample-entry"),
        )
    }

    @Test
    fun rejectsInvalidIdsAndUnexpectedQueryParameters() {
        listOf("", "..", "a/b", "%2F", "%252F", "a?admin=true", "a".repeat(65)).forEach {
            assertTrue(
                demoDeepLinkResolver.resolve("stillswarm-demo://app/entry/$it")
                    is DeepLinkResult.Invalid
            )
        }
        assertEquals(
            DeepLinkResult.Unsupported,
            demoDeepLinkResolver.resolve("stillswarm-demo://app/unknown"),
        )
    }
}
