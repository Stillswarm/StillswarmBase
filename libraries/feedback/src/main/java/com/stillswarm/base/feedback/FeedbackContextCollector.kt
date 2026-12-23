package com.stillswarm.base.feedback

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.stillswarm.base.telemetry.BreadcrumbProvider
import com.stillswarm.base.telemetry.sanitizeBreadcrumb
import java.util.Locale

/** Static build facts about the host app. Never includes secrets. */
data class AppBuildMetadata(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
) {
    companion object {
        @Suppress("DEPRECATION")
        fun fromContext(context: Context): AppBuildMetadata {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
            return AppBuildMetadata(
                applicationId = context.packageName,
                versionName = info.versionName.orEmpty(),
                versionCode = code,
            )
        }
    }
}

private const val LOW_RAM_MB = 3072
private const val HIGH_RAM_MB = 6144
private const val BYTES_PER_MB = 1024L * 1024L
private const val MAX_ROUTE_LENGTH = 120
private const val MAX_FLAG_VALUE = 100
private val NUMERIC_PATH_SEGMENT = Regex("(?<=/)\\d+(?=/|$)")

/**
 * Pure device classification based on total physical device RAM in MiB ([ramClassMb]) and the platform
 * low-RAM flag so it can be unit-tested without an Android runtime.
 */
fun classifyDeviceTier(
    ramClassMb: Int,
    isLowRamDevice: Boolean,
): DeviceTier =
    when {
        isLowRamDevice || ramClassMb < LOW_RAM_MB -> DeviceTier.Low
        ramClassMb >= HIGH_RAM_MB -> DeviceTier.High
        else -> DeviceTier.Mid
    }

/** Removes query strings, fragments, UUIDs, and concrete numeric path segments so diagnostics never carry user IDs. */
fun sanitizeRouteForDiagnostics(route: String?): String {
    if (route.isNullOrBlank()) return "unknown"
    val base =
        route
            .substringBefore('?')
            .substringBefore('#')
            .replace(NUMERIC_PATH_SEGMENT, "[id]")
    return sanitizeBreadcrumb(base, MAX_ROUTE_LENGTH).ifBlank { "unknown" }
}

/** Collects the diagnostics attached to every report. All providers are optional and app-supplied. */
class FeedbackDiagnosticsCollector(
    private val metadata: AppBuildMetadata,
    private val deviceProvider: () -> DeviceInfo,
    private val routeProvider: () -> String? = { null },
    private val breadcrumbProvider: BreadcrumbProvider = BreadcrumbProvider { emptyList() },
    private val configFlagsProvider: () -> Map<String, String> = { emptyMap() },
    private val entitlementProvider: () -> String = { "unknown" },
    private val localeProvider: () -> String = { Locale.getDefault().toLanguageTag() },
) {
    /** Snapshot of coarse device characteristics ([ramClassMb] is total physical RAM in MiB). */
    data class DeviceInfo(
        val sdkInt: Int,
        val model: String,
        val ramClassMb: Int,
        val isLowRamDevice: Boolean,
    )

    fun collect(): FeedbackDiagnostics =
        deviceProvider().let { device ->
            FeedbackDiagnostics(
                applicationId = metadata.applicationId,
                versionName = metadata.versionName,
                versionCode = metadata.versionCode,
                sdkInt = device.sdkInt,
                deviceTier = classifyDeviceTier(device.ramClassMb, device.isLowRamDevice).wireName,
                deviceModel = sanitizeBreadcrumb(device.model, 100),
                ramClassMb = device.ramClassMb,
                localeTag = localeProvider(),
                currentRoute = sanitizeRouteForDiagnostics(routeProvider()),
                entitlementStatus = sanitizeBreadcrumb(entitlementProvider(), MAX_FLAG_VALUE),
                configFlags = configFlagsProvider().entries.take(MAX_FLAGS).associate { (k, v) ->
                    k.take(MAX_FLAG_VALUE) to v.take(MAX_FLAG_VALUE)
                },
                breadcrumbs = breadcrumbProvider.recentBreadcrumbs().takeLast(MAX_BREADCRUMBS),
            )
        }

    companion object {
        private const val MAX_FLAGS = 25
        private const val MAX_BREADCRUMBS = 30

        /** Device info from the platform; reads total physical RAM in MiB (not per-app heap class). */
        fun deviceInfoFromContext(context: Context): DeviceInfo {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamMb = (memInfo.totalMem / BYTES_PER_MB).toInt()
            return DeviceInfo(
                sdkInt = Build.VERSION.SDK_INT,
                model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                ramClassMb = totalRamMb,
                isLowRamDevice = am?.isLowRamDevice ?: false,
            )
        }
    }
}
