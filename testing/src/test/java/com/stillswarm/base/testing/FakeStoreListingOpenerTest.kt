package com.stillswarm.base.testing

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeStoreListingOpenerTest {
    @Test
    fun recordsOpenedPackagesReturnsConfiguredResultAndResets() {
        val opener = FakeStoreListingOpener()
        val context = object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.stillswarm.sample"
        }

        assertTrue(opener.openStoreListing(context))
        assertEquals(1, opener.openCount)
        assertEquals(listOf("com.stillswarm.sample"), opener.openedPackages)

        opener.succeeds = false
        assertFalse(opener.openStoreListing(context))
        assertEquals(2, opener.openCount)

        opener.reset()
        assertEquals(0, opener.openCount)
        assertTrue(opener.openedPackages.isEmpty())
    }
}
