package com.example.stillswarmbase

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.stillswarm.base.config.ConfigKey
import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.config.RemoteConfigSource
import com.stillswarm.base.firebase.appcheck.FirebaseAppCheckTokenProvider
import com.stillswarm.base.firebase.config.FirebaseRemoteConfigSource
import com.stillswarm.base.firebase.telemetry.FirebaseTelemetry
import com.stillswarm.base.storage.defaultPreferenceStore
import com.stillswarm.base.feedback.AppBuildMetadata
import com.stillswarm.base.feedback.FeedbackDiagnosticsCollector
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.feedback.FeedbackTransport
import com.stillswarm.base.feedback.FeedbackTransportResult
import com.stillswarm.base.feedback.FeedbackResponse
import com.stillswarm.base.feedback.FeedbackPayload
import com.stillswarm.base.feedback.ScreenshotFeedbackTransport
import com.stillswarm.base.feedback.ScreenshotOutcome
import com.stillswarm.base.feedback.HttpUrlConnectionFeedbackTransport
import com.stillswarm.base.feedback.preferenceFeedbackClientIdProvider
import com.stillswarm.base.notifications.AndroidNotificationConfig
import com.stillswarm.base.notifications.NotificationChannelSpec
import com.stillswarm.base.notifications.NotificationImportance
import com.stillswarm.base.notifications.NotificationScheduler
import com.stillswarm.base.notifications.StillswarmNotifications
import com.stillswarm.base.telemetry.BufferedTelemetry
import com.stillswarm.base.telemetry.Telemetry
import kotlinx.coroutines.*

internal object DemoConfigKeys {
    val welcome =
        ConfigKey.string(
            name = "welcome_text",
            defaultValue = "Welcome",
            validate = { it.isNotBlank() && it.length <= 80 },
        )
    val suggestions = ConfigKey.boolean(name = "suggestions_enabled", defaultValue = false)
    val limit = ConfigKey.int(
        name = "daily_limit",
        defaultValue = 5,
        validate = { it in 1..100 },
    )
    val all = listOf(welcome, suggestions, limit)
}

/** One config session per process, independent of Activity recreation and screen navigation. */
open class DemoApplication : Application() {
    protected open val realBillingEnabled: Boolean = true
    internal var billingSetupError: String? = null
        private set

    internal val playBilling by lazy {
        if (
            !realBillingEnabled ||
                BuildConfig.BILLING_PRODUCT_ID.isBlank() ||
                BuildConfig.BILLING_PUBLIC_KEY.isBlank()
        )
            null
        else
            runCatching {
                    com.stillswarm.base.play.billing.PlayBilling(
                        context = this,
                        productIds = setOf(BuildConfig.BILLING_PRODUCT_ID),
                        verifier =
                            com.stillswarm.base.play.billing.LocalSignatureVerifier(
                                base64PublicKey = BuildConfig.BILLING_PUBLIC_KEY,
                                packageName = packageName,
                            ),
                        cache =
                            com.stillswarm.base.billing.PreferenceEntitlementCache(
                                storage = defaultPreferenceStore(this),
                                namespace = "demo_play",
                            ),
                    )
                }
                .getOrElse {
                    billingSetupError =
                        "Invalid billing configuration. Check the app licensing public key in local.properties."
                    null
                }
    }

    internal lateinit var telemetry: Telemetry
        private set

    /** Latest sanitised route, reported by the navigation handler for feedback diagnostics. */
    @Volatile internal var currentRoute: String = "unknown"

    private lateinit var bufferedTelemetry: BufferedTelemetry

    internal var simulateImageFailure by androidx.compose.runtime.mutableStateOf(false)

    /** Real relay when `feedback.relayUrl` is set in local.properties; otherwise reports are accepted locally. */
    protected open fun createFeedbackTransport(): FeedbackTransport =
        if (BuildConfig.FEEDBACK_RELAY_URL.isBlank()) {
            object : ScreenshotFeedbackTransport {
                override suspend fun send(payload: FeedbackPayload) = FeedbackTransportResult.Delivered(null)
                override suspend fun screenshotsAvailable() = true
                override suspend fun requestUpload(payload: FeedbackPayload): FeedbackResponse =
                    FeedbackResponse(send(payload)) {
                        if (simulateImageFailure) ScreenshotOutcome.Omitted else ScreenshotOutcome.Stored
                    }
            }
        } else {
            HttpUrlConnectionFeedbackTransport(
                relayBaseUrl = BuildConfig.FEEDBACK_RELAY_URL,
                attestation =
                    if (BuildConfig.FEEDBACK_RELAY_URL.startsWith("https://")) {
                        FirebaseAppCheckTokenProvider()
                    } else {
                        null
                    },
                clientIdProvider =
                    preferenceFeedbackClientIdProvider(
                        storage = defaultPreferenceStore(this),
                        namespace = "demo",
                    ),
            )
        }

    internal val feedbackSession by lazy {
        FeedbackSession(
            storage = defaultPreferenceStore(this),
            transport = createFeedbackTransport(),
            diagnostics =
                FeedbackDiagnosticsCollector(
                    metadata = AppBuildMetadata.fromContext(this),
                    deviceProvider = { FeedbackDiagnosticsCollector.deviceInfoFromContext(this) },
                    routeProvider = { currentRoute },
                    breadcrumbProvider = bufferedTelemetry,
                    configFlagsProvider = {
                        config.state.value.snapshot.booleanFlags().mapValues { it.value.toString() }
                    },
                ),
            namespace = "demo",
        )
    }

    protected open fun createTelemetry(): Telemetry =
        FirebaseTelemetry(
            analytics = FirebaseAnalytics.getInstance(this),
            crashlytics = FirebaseCrashlytics.getInstance(),
            analyticsEnabled = true,
            crashReportingEnabled = true,
            onFailure = { failure ->
                if (BuildConfig.DEBUG)
                    android.util.Log.w("DemoTelemetry", "Telemetry SDK call failed", failure)
            },
        )

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal lateinit var config: ConfigSession
        private set

    protected open fun createRemoteSource(): RemoteConfigSource =
        FirebaseRemoteConfigSource(
            remoteConfig = FirebaseRemoteConfig.getInstance(),
            minimumFetchIntervalSeconds = if (BuildConfig.DEBUG) 0 else 43_200,
        )

    protected open val configNamespace: String = "demo_firebase"

    internal lateinit var notificationScheduler: NotificationScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.FEEDBACK_RELAY_URL.startsWith("https://")) {
            FirebaseAppCheckTokenProvider.installPlayIntegrity()
        }
        bufferedTelemetry = BufferedTelemetry(delegate = createTelemetry())
        telemetry = bufferedTelemetry
        notificationScheduler = StillswarmNotifications.initialize(
            context = this,
            config = AndroidNotificationConfig(
                defaultSmallIconResId = R.mipmap.ic_launcher,
            ),
        )
        notificationScheduler.registerChannels(
            listOf(
                NotificationChannelSpec(
                    id = DEMO_NOTIFICATIONS_CHANNEL_ID,
                    name = "Demo reminders",
                    description = "Sample notifications from the Stillswarm Base gallery.",
                    importance = NotificationImportance.DEFAULT,
                ),
            ),
        )
        config =
            ConfigSession(
                keys = DemoConfigKeys.all,
                storage = defaultPreferenceStore(this),
                remoteSource = createRemoteSource(),
                fetchTimeoutMillis = 5_000,
                namespace = configNamespace,
            )
        appScope.launch {
            val started = android.os.SystemClock.elapsedRealtime()
            config.start()
            if (BuildConfig.DEBUG) {
                android.util.Log.i(
                    "DemoConfig",
                    "Startup finished in ${android.os.SystemClock.elapsedRealtime() - started}ms; " +
                        "fetch=${config.state.value.fetchStatus}; " +
                        "welcomeSource=${config.state.value.snapshot.source(DemoConfigKeys.welcome)}",
                )
            }
        }
    }

    companion object {
        const val DEMO_NOTIFICATIONS_CHANNEL_ID = "demo_reminders"
    }
}
