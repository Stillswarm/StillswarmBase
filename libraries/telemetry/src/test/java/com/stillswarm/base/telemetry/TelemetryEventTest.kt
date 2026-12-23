package com.stillswarm.base.telemetry

import org.junit.Assert.*
import org.junit.Test

class TelemetryEventTest {
    @Test
    fun eventCopiesParameters() {
        val parameters = mutableMapOf<String, TelemetryValue>("count" to TelemetryValue.Integer(1))
        val event = TelemetryEvent(name = "item_click", parameters = parameters)
        parameters.clear()
        assertEquals(TelemetryValue.Integer(1), event.parameters["count"])
    }

    @Test
    fun invalidNamesAndReservedPrefixesAreRejected() {
        listOf(
                "",
                "bad-name",
                "1event",
                "firebase_event",
                "google_event",
                "ga_event",
                "screen_view",
                "a".repeat(41),
            )
            .forEach {
                try {
                    TelemetryEvent(it)
                    fail("Expected invalid name rejection")
                } catch (_: IllegalArgumentException) {}
            }
    }

    @Test
    fun parameterLimitsAndNonFiniteValuesAreRejected() {
        try {
            TelemetryValue.Decimal(Double.NaN)
            fail("Expected rejection")
        } catch (_: IllegalArgumentException) {}
        try {
            TelemetryValue.Text("x".repeat(101))
            fail("Expected rejection")
        } catch (_: IllegalArgumentException) {}
        try {
            TelemetryEvent(
                name = "event",
                parameters = (1..26).associate { "key$it" to TelemetryValue.Integer(it.toLong()) },
            )
            fail("Expected rejection")
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun sanitizeRedactsEmailsQueriesIdsAndWhitespace() {
        assertEquals("a b", sanitizeBreadcrumb("a\n\tb"))
        assertEquals("mail [redacted-email] now", sanitizeBreadcrumb("mail me@example.com now"))
        assertEquals(
            "open https://x.io/p?[redacted-query]",
            sanitizeBreadcrumb("open https://x.io/p?token=abc"),
        )
        assertEquals(
            "user [id] order [id]",
            sanitizeBreadcrumb("user 550e8400-e29b-41d4-a716-446655440000 order 987654"),
        )
        assertEquals(5, sanitizeBreadcrumb("abcdefgh", maxLength = 5).length)
    }

    @Test
    fun bufferedTelemetryKeepsBoundedNamesOnly() {
        val buffered = BufferedTelemetry(delegate = NoOpTelemetry, maxEntries = 3)
        buffered.screen("Home")
        buffered.track(
            TelemetryEvent(
                name = "export_clicked",
                parameters = mapOf("who" to TelemetryValue.Text("secret")),
            ),
        )
        buffered.breadcrumb("hello me@example.com")
        buffered.breadcrumb("   ")
        assertEquals(
            listOf("screen:Home", "event:export_clicked", "hello [redacted-email]"),
            buffered.recentBreadcrumbs(),
        )
        buffered.breadcrumb("fourth")
        assertEquals("event:export_clicked", buffered.recentBreadcrumbs().first())
        assertEquals(3, buffered.recentBreadcrumbs().size)
        buffered.clearBreadcrumbs()
        assertTrue(buffered.recentBreadcrumbs().isEmpty())
    }
}
