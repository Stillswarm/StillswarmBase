package com.stillswarm.base.growth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the app's store listing directly. Use this for explicit user CTAs ("Update" and
 * "Rate on Google Play") — never call `ReviewLauncher.launchReview` from a button tap.
 */
fun interface StoreListingOpener {
    fun openStoreListing(context: Context): Boolean
}

/**
 * Opens Google Play Store listing for the host app (or [applicationIdOverride]).
 * Tries the native Play Store app (`market://`), then generic `market://`, then the HTTPS web
 * listing. Safely returns `false` if no handler is installed.
 */
class PlayStoreListingOpener(
    private val applicationIdOverride: String? = null,
) : StoreListingOpener {
    override fun openStoreListing(context: Context): Boolean {
        val packageName = applicationIdOverride?.takeIf { it.isNotBlank() } ?: context.packageName
        val marketUri = Uri.parse("market://details?id=$packageName")
        val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageName")

        val playStoreIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
            setPackage(PLAY_STORE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val marketIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val webIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return tryStart(context, playStoreIntent) ||
            tryStart(context, marketIntent) ||
            tryStart(context, webIntent)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean =
        try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

    private companion object {
        const val PLAY_STORE_PACKAGE = "com.android.vending"
    }
}
