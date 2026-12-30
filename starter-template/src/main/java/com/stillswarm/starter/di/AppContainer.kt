package com.stillswarm.starter.di

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.stillswarm.base.billing.Billing
import com.stillswarm.base.billing.PreferenceEntitlementCache
import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.feedback.AppBuildMetadata
import com.stillswarm.base.feedback.FeedbackDiagnosticsCollector
import com.stillswarm.base.feedback.FeedbackSession
import com.stillswarm.base.feedback.FeedbackTransport
import com.stillswarm.base.feedback.FeedbackTransportResult
import com.stillswarm.base.feedback.HttpUrlConnectionFeedbackTransport
import com.stillswarm.base.feedback.preferenceFeedbackClientIdProvider
import com.stillswarm.base.firebase.appcheck.FirebaseAppCheckTokenProvider
import com.stillswarm.base.firebase.config.FirebaseRemoteConfigSource
import com.stillswarm.base.growth.PlayStoreListingOpener
import com.stillswarm.base.growth.ReviewLauncher
import com.stillswarm.base.growth.ReviewSession
import com.stillswarm.base.growth.StoreListingOpener
import com.stillswarm.base.growth.UpdateGateSession
import com.stillswarm.base.notifications.AndroidNotificationConfig
import com.stillswarm.base.notifications.NotificationChannelSpec
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationImportance
import com.stillswarm.base.notifications.NotificationScheduler
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.ScheduledNotification
import com.stillswarm.base.notifications.StillswarmNotifications
import com.stillswarm.base.play.billing.LocalSignatureVerifier
import com.stillswarm.base.play.billing.PlayBilling
import com.stillswarm.base.play.review.PlayReviewLauncher
import com.stillswarm.base.storage.DataStorePreferenceStore
import com.stillswarm.base.storage.PreferenceStore
import com.stillswarm.base.storage.defaultPreferenceStore
import com.stillswarm.base.telemetry.Telemetry
import com.stillswarm.starter.BuildConfig
import com.stillswarm.starter.R
import com.stillswarm.starter.config.AppConfigKeys
import com.stillswarm.starter.data.AppPreferencesRepository
import com.stillswarm.starter.telemetry.AppTelemetryFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Dedicated DataStores excluded from cloud backup and device transfer via backup_rules.xml
// and data_extraction_rules.xml so cached entitlements and queued feedback never leak across installs.
private val Context.entitlementDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stillswarm_entitlements",
)
private val Context.feedbackDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stillswarm_feedback",
)
private val Context.growthDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stillswarm_growth",
)

object StarterNotifications {
    const val REMINDERS_CHANNEL_ID = "reminders"
    const val DAILY_REMINDER_ID = "daily_checkin"
    const val DAILY_REMINDER_HOUR = 9
    const val DAILY_REMINDER_MINUTE = 0
}

interface AppContainer {
    val preferencesRepository: AppPreferencesRepository
    val configSession: ConfigSession
    val telemetry: Telemetry
    val billing: Billing?
    val playBilling: PlayBilling?
    val feedbackSession: FeedbackSession
    val notificationScheduler: NotificationScheduler
    val dailyReminderNotification: ScheduledNotification
    val updateGateSession: UpdateGateSession
    val reviewSession: ReviewSession
    val reviewLauncher: ReviewLauncher
    val storeListingOpener: StoreListingOpener
    val billingProductId: String
    val billingSetupMessage: String?

    fun start()
    fun onRouteChanged(route: String)
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val userPreferences: PreferenceStore = defaultPreferenceStore(appContext)
    private val entitlementPreferences: PreferenceStore = DataStorePreferenceStore(appContext.entitlementDataStore)
    private val feedbackPreferences: PreferenceStore = DataStorePreferenceStore(appContext.feedbackDataStore)
    private val growthPreferences: PreferenceStore = DataStorePreferenceStore(appContext.growthDataStore)

    override val preferencesRepository = AppPreferencesRepository(userPreferences)

    private val bufferedTelemetry = AppTelemetryFactory.create(
        analytics = FirebaseAnalytics.getInstance(appContext),
        crashlytics = FirebaseCrashlytics.getInstance(),
    )
    override val telemetry: Telemetry = bufferedTelemetry

    override val configSession = ConfigSession(
        keys = AppConfigKeys.all,
        storage = userPreferences,
        remoteSource = FirebaseRemoteConfigSource(
            remoteConfig = FirebaseRemoteConfig.getInstance(),
            minimumFetchIntervalSeconds = if (BuildConfig.DEBUG) 0L else REMOTE_CONFIG_FETCH_INTERVAL_SECONDS,
        ),
        fetchTimeoutMillis = CONFIG_FETCH_TIMEOUT_MILLIS,
        namespace = "starter_firebase",
    )

    override val billingProductId: String = BuildConfig.BILLING_PRODUCT_ID

    private var internalBillingSetupMessage: String? = null
    override val billingSetupMessage: String?
        get() = internalBillingSetupMessage

    override val playBilling: PlayBilling? = createPlayBilling()
    override val billing: Billing? = playBilling

    @Volatile
    private var currentRoute: String = "unknown"

    override val feedbackSession: FeedbackSession = FeedbackSession(
        storage = feedbackPreferences,
        transport = createFeedbackTransport(),
        diagnostics = FeedbackDiagnosticsCollector(
            metadata = AppBuildMetadata.fromContext(appContext),
            deviceProvider = { FeedbackDiagnosticsCollector.deviceInfoFromContext(appContext) },
            routeProvider = { currentRoute },
            breadcrumbProvider = bufferedTelemetry,
            configFlagsProvider = {
                configSession.state.value.snapshot.booleanFlags().mapValues { it.value.toString() }
            },
            entitlementProvider = { resolveEntitlementLabel() },
        ),
        namespace = "starter_feedback",
    )

    override val notificationScheduler: NotificationScheduler = StillswarmNotifications.initialize(
        context = appContext,
        config = AndroidNotificationConfig(
            defaultSmallIconResId = R.mipmap.ic_launcher,
        ),
    )

    override val dailyReminderNotification: ScheduledNotification = ScheduledNotification(
        id = StarterNotifications.DAILY_REMINDER_ID,
        content = NotificationContent(
            channelId = StarterNotifications.REMINDERS_CHANNEL_ID,
            title = appContext.getString(R.string.notification_daily_title),
            body = appContext.getString(R.string.notification_daily_body),
            deepLinkUri = "${appContext.getString(R.string.deep_link_scheme)}://app/home",
        ),
        trigger = NotificationTrigger.WallClock(
            hour = StarterNotifications.DAILY_REMINDER_HOUR,
            minute = StarterNotifications.DAILY_REMINDER_MINUTE,
        ),
    )

    override val updateGateSession: UpdateGateSession = UpdateGateSession(
        installedVersionName = BuildConfig.VERSION_NAME,
        configSession = configSession,
        storage = growthPreferences,
        namespace = "starter_growth",
    )

    override val reviewSession: ReviewSession = ReviewSession(
        storage = growthPreferences,
        configSession = configSession,
        namespace = "starter_growth",
    )

    override val reviewLauncher: ReviewLauncher = PlayReviewLauncher(context = appContext)

    override val storeListingOpener: StoreListingOpener = PlayStoreListingOpener()
    override fun start() {
        notificationScheduler.registerChannels(
            listOf(
                NotificationChannelSpec(
                    id = StarterNotifications.REMINDERS_CHANNEL_ID,
                    name = appContext.getString(R.string.notification_channel_reminders_name),
                    description = appContext.getString(R.string.notification_channel_reminders_description),
                    importance = NotificationImportance.DEFAULT,
                ),
            ),
        )
        if (hasLiveFirebaseProject()) {
            FirebaseAppCheckTokenProvider.installPlayIntegrity()
        }
        appScope.launch {
            val prefs = preferencesRepository.observe().first()
            if (prefs.dailyReminderEnabled) {
                notificationScheduler.schedule(dailyReminderNotification)
            }
        }
        appScope.launch {
            preferencesRepository.observe().collect { prefs ->
                telemetry.setAnalyticsEnabled(prefs.analyticsEnabled)
                telemetry.setCrashReportingEnabled(prefs.crashReportingEnabled)
            }
        }
        appScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            configSession.start()
            if (BuildConfig.DEBUG) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                Log.i(
                    TAG,
                    "Config started in ${elapsed}ms; status=${configSession.state.value.fetchStatus}",
                )
            }
        }
        appScope.launch { updateGateSession.start() }
        appScope.launch { reviewSession.start() }
    }

    override fun onRouteChanged(route: String) {
        currentRoute = route
        telemetry.screen(route)
    }

    private fun createPlayBilling(): PlayBilling? {
        if (BuildConfig.BILLING_PRODUCT_ID.isBlank() || BuildConfig.BILLING_PUBLIC_KEY.isBlank()) {
            return null
        }
        return runCatching {
            PlayBilling(
                context = appContext,
                productIds = setOf(BuildConfig.BILLING_PRODUCT_ID),
                verifier = LocalSignatureVerifier(
                    base64PublicKey = BuildConfig.BILLING_PUBLIC_KEY,
                    packageName = appContext.packageName,
                ),
                cache = PreferenceEntitlementCache(
                    storage = entitlementPreferences,
                    namespace = "starter_play",
                ),
            )
        }.getOrElse { error ->
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Failed to initialize PlayBilling", error)
            }
            internalBillingSetupMessage = "Invalid billing configuration. Check billing.publicKey."
            null
        }
    }

    private fun createFeedbackTransport(): FeedbackTransport {
        val relayUrl = BuildConfig.FEEDBACK_RELAY_URL
        if (relayUrl.isBlank()) {
            return FeedbackTransport { FeedbackTransportResult.Delivered(issueNumber = null) }
        }
        return HttpUrlConnectionFeedbackTransport(
            relayBaseUrl = relayUrl,
            attestation = if (relayUrl.startsWith("https://")) FirebaseAppCheckTokenProvider() else null,
            clientIdProvider = preferenceFeedbackClientIdProvider(
                storage = feedbackPreferences,
                namespace = "starter_feedback",
            ),
        )
    }

    private fun resolveEntitlementLabel(): String {
        val activeBilling = billing ?: return "unconfigured"
        return if (billingProductId in activeBilling.state.value.ownedProductIds) "entitled" else "free"
    }

    private fun hasLiveFirebaseProject(): Boolean =
        runCatching {
            val projectId = FirebaseApp.getInstance().options.projectId.orEmpty()
            projectId.isNotBlank() && !projectId.endsWith("-ci-placeholder")
        }.getOrDefault(false)

    private companion object {
        const val TAG = "StarterContainer"
        const val CONFIG_FETCH_TIMEOUT_MILLIS = 5_000L
        const val REMOTE_CONFIG_FETCH_INTERVAL_SECONDS = 43_200L
    }
}
