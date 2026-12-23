package com.stillswarm.starter.telemetry

import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.stillswarm.base.firebase.telemetry.FirebaseTelemetry
import com.stillswarm.base.telemetry.BufferedTelemetry
import com.stillswarm.base.telemetry.Telemetry
import com.stillswarm.starter.BuildConfig

object AppTelemetryFactory {
    private const val TAG = "AppTelemetry"

    /**
     * Creates a privacy-first [BufferedTelemetry] wrapping [FirebaseTelemetry].
     * Both collection flags start disabled until user consent is loaded from preferences.
     */
    fun create(
        analytics: FirebaseAnalytics,
        crashlytics: FirebaseCrashlytics,
    ): BufferedTelemetry {
        val delegate: Telemetry = FirebaseTelemetry(
            analytics = analytics,
            crashlytics = crashlytics,
            analyticsEnabled = false,
            crashReportingEnabled = false,
            onFailure = { failure ->
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Telemetry SDK call failed", failure)
                }
            },
        )
        return BufferedTelemetry(delegate = delegate)
    }
}
