package com.stillswarm.base.feedback

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackContextCollectorTest {
    @Test
    fun deviceTierBoundariesUsePhysicalRamMb() {
        assertEquals(DeviceTier.Low, classifyDeviceTier(ramClassMb = 2048, isLowRamDevice = false))
        assertEquals(DeviceTier.Low, classifyDeviceTier(ramClassMb = 8192, isLowRamDevice = true))
        assertEquals(DeviceTier.Mid, classifyDeviceTier(ramClassMb = 4096, isLowRamDevice = false))
        assertEquals(DeviceTier.High, classifyDeviceTier(ramClassMb = 6144, isLowRamDevice = false))
    }

    @Test
    fun routeSanitizerStripsQueryIdsAndBlankWhilePreservingPlaceholders() {
        assertEquals("a/b", sanitizeRouteForDiagnostics("a/b?x=1#frag"))
        assertEquals("detail/[id]", sanitizeRouteForDiagnostics("detail/42?token=secret"))
        assertEquals(
            "user/[id]/profile",
            sanitizeRouteForDiagnostics("user/550e8400-e29b-41d4-a716-446655440000/profile"),
        )
        assertEquals("detail/{entryId}", sanitizeRouteForDiagnostics("detail/{entryId}"))
        assertEquals("unknown", sanitizeRouteForDiagnostics(null))
        assertEquals("unknown", sanitizeRouteForDiagnostics("  "))
    }

    @Test
    fun validationFlagsLengths() {
        val draft =
            FeedbackDraft(
                category = FeedbackCategory.Ux,
                message = "x".repeat(2001),
                contact = "c".repeat(121),
            )
        assertEquals(
            listOf(FeedbackValidationIssue.MessageTooLong, FeedbackValidationIssue.ContactTooLong),
            draft.validate(),
        )
    }
}
