package com.stillswarm.base.firebase.appcheck

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirebaseAppCheckTokenProviderTest {
    @Test
    fun returnsTokenFromClient() = runTest {
        assertEquals("abc", FirebaseAppCheckTokenProvider(AppCheckClient { "abc" }).token())
    }

    @Test
    fun failureAndBlankBecomeNull() = runTest {
        assertNull(FirebaseAppCheckTokenProvider(AppCheckClient { error("boom") }).token())
        assertNull(FirebaseAppCheckTokenProvider(AppCheckClient { " " }).token())
    }
}
