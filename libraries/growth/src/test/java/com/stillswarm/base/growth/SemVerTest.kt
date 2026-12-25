package com.stillswarm.base.growth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerTest {
    @Test
    fun parseStrictAcceptsCanonicalTriplet() {
        val parsed = SemVer.parseStrictOrNull("1.12.3")
        assertEquals(
            SemVer(
                major = 1,
                minor = 12,
                patch = 3,
            ),
            parsed,
        )
    }

    @Test
    fun parseStrictRejectsTwoSegmentAndSuffixes() {
        assertNull(SemVer.parseStrictOrNull("1.2"))
        assertNull(SemVer.parseStrictOrNull("1.2.3-beta1"))
        assertNull(SemVer.parseStrictOrNull("1.2.3+45"))
        assertNull(SemVer.parseStrictOrNull("v1.2.3"))
        assertNull(SemVer.parseStrictOrNull(""))
        assertNull(SemVer.parseStrictOrNull("1.a.3"))
    }

    @Test
    fun parseInstalledSupportsTwoSegmentsAndLocalSuffixes() {
        assertEquals(
            SemVer(
                major = 1,
                minor = 0,
                patch = 0,
            ),
            SemVer.parseInstalledOrNull("1.0"),
        )
        assertEquals(
            SemVer(
                major = 2,
                minor = 4,
                patch = 1,
            ),
            SemVer.parseInstalledOrNull("2.4.1-debug+99"),
        )
        assertNull(SemVer.parseInstalledOrNull("dev-build"))
        assertNull(SemVer.parseInstalledOrNull(""))
    }

    @Test
    fun comparesMajorMinorPatchNumerically() {
        val older = SemVer(
            major = 1,
            minor = 2,
            patch = 0,
        )
        val newerMinor = SemVer(
            major = 1,
            minor = 10,
            patch = 0,
        )
        val newerMajor = SemVer(
            major = 2,
            minor = 0,
            patch = 0,
        )
        assertTrue(older < newerMinor)
        assertTrue(newerMinor < newerMajor)
    }
}
