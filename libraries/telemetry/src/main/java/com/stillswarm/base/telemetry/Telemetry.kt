package com.stillswarm.base.telemetry

sealed interface TelemetryValue {
    data class Text(val value: String) : TelemetryValue {
        init {
            require(value.length <= 100) { "Telemetry text must be at most 100 characters" }
        }
    }

    data class Integer(val value: Long) : TelemetryValue

    data class Decimal(val value: Double) : TelemetryValue {
        init {
            require(value.isFinite())
        }
    }

    data class Flag(val value: Boolean) : TelemetryValue
}

/** Use stable app-owned names and categorical values; never pass free-form user content. */
class TelemetryEvent(name: String, parameters: Map<String, TelemetryValue> = emptyMap()) {
    val name = name.also(::validateTelemetryName)
    val parameters = parameters.toMap()

    init {
        require(name != "screen_view") { "Use screen() for screen views" }
        require(parameters.size <= 25) { "At most 25 parameters per event" }
        parameters.keys.forEach(::validateTelemetryName)
    }
}

internal fun validateTelemetryName(name: String) {
    require(name.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,39}"))) { "Invalid telemetry name: $name" }
    require(listOf("firebase_", "google_", "ga_").none(name::startsWith)) {
        "Reserved telemetry prefix"
    }
}

interface Analytics {
    val analyticsEnabled: Boolean

    fun setAnalyticsEnabled(enabled: Boolean)

    fun track(event: TelemetryEvent)

    /** Explicit screen impression; call on entry, not every recomposition. */
    fun screen(name: String)
}

interface CrashReporter {
    val crashReportingEnabled: Boolean

    fun setCrashReportingEnabled(enabled: Boolean)

    fun breadcrumb(message: String)

    fun recordException(error: Throwable)
}

interface Telemetry : Analytics, CrashReporter

/** Safe default for previews or apps that do not collect telemetry. */
object NoOpTelemetry : Telemetry {
    override val analyticsEnabled = false
    override val crashReportingEnabled = false

    override fun setAnalyticsEnabled(enabled: Boolean) = Unit

    override fun setCrashReportingEnabled(enabled: Boolean) = Unit

    override fun track(event: TelemetryEvent) = Unit

    override fun screen(name: String) = Unit

    override fun breadcrumb(message: String) = Unit

    override fun recordException(error: Throwable) = Unit
}

/** Supplies recent non-PII breadcrumbs, oldest first, for diagnostics such as in-app feedback. */
fun interface BreadcrumbProvider {
    fun recentBreadcrumbs(): List<String>
}

private val EMAIL_PATTERN = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
private val QUERY_PATTERN = Regex("(https?://[^\\s?]+)\\?[^\\s]*")
private val UUID_PATTERN =
    Regex("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b")
private val LONG_HEX_OR_NUMERIC_ID = Regex("\\b(?:[0-9]{4,}|[0-9a-fA-F]{16,})\\b")
private val WHITESPACE_PATTERN = Regex("\\s+")

/** Collapses whitespace, redacts emails, URL query strings, UUIDs and long IDs, and truncates to [maxLength]. */
fun sanitizeBreadcrumb(raw: String, maxLength: Int = 120): String =
    raw.replace(WHITESPACE_PATTERN, " ")
        .trim()
        .replace(EMAIL_PATTERN, "[redacted-email]")
        .replace(QUERY_PATTERN, "$1?[redacted-query]")
        .replace(UUID_PATTERN, "[id]")
        .replace(LONG_HEX_OR_NUMERIC_ID, "[id]")
        .take(maxLength)

/**
 * Decorator that keeps a bounded in-memory ring of non-PII breadcrumbs. Screens are recorded by name,
 * events by name only (never parameter values), and breadcrumbs after sanitising.
 */
class BufferedTelemetry(
    private val delegate: Telemetry,
    private val maxEntries: Int = 30,
) : Telemetry by delegate, BreadcrumbProvider {
    private val lock = Any()
    private val entries = ArrayDeque<String>()

    init {
        require(maxEntries in 1..100) { "maxEntries must be in 1..100" }
    }

    override fun track(event: TelemetryEvent) {
        delegate.track(event)
        record("event:${event.name}")
    }

    override fun screen(name: String) {
        delegate.screen(name)
        record("screen:$name")
    }

    override fun breadcrumb(message: String) {
        delegate.breadcrumb(message)
        record(message)
    }

    override fun recentBreadcrumbs(): List<String> = synchronized(lock) { entries.toList() }

    fun clearBreadcrumbs() = synchronized(lock) { entries.clear() }

    private fun record(raw: String) {
        val clean = sanitizeBreadcrumb(raw)
        if (clean.isBlank()) return
        synchronized(lock) {
            entries.addLast(clean)
            while (entries.size > maxEntries) entries.removeFirst()
        }
    }
}
