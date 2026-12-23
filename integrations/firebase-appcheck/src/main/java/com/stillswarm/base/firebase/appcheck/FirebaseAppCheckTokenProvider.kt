package com.stillswarm.base.firebase.appcheck

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.stillswarm.base.feedback.AttestationTokenProvider
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.tasks.await

internal fun interface AppCheckClient {
    suspend fun token(): String
}

/**
 * [AttestationTokenProvider] backed by Firebase App Check. Returns null on any failure so feedback
 * falls back to a queued retry instead of crashing.
 */
class FirebaseAppCheckTokenProvider internal constructor(
    private val client: AppCheckClient,
) : AttestationTokenProvider {
    constructor(appCheck: FirebaseAppCheck = FirebaseAppCheck.getInstance()) : this(
        client = AppCheckClient { appCheck.getAppCheckToken(false).await().token },
    )

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    override suspend fun token(): String? =
        try {
            client.token().takeIf { it.isNotBlank() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            null
        }

    companion object {
        /** Installs the Play Integrity provider. Call once from `Application.onCreate` after `FirebaseApp` init. */
        fun installPlayIntegrity(appCheck: FirebaseAppCheck = FirebaseAppCheck.getInstance()) {
            appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
        }
    }
}
