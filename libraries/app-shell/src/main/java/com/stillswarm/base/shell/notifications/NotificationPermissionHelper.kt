package com.stillswarm.base.shell.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.stillswarm.base.notifications.NotificationSettingsIntents
import com.stillswarm.base.shell.R
import com.stillswarm.base.shell.pages.SettingsActionRow
import com.stillswarm.base.shell.pages.SettingsSwitchRow

/** Live notification permission and channel availability state backed by the OS. */
@Stable
class NotificationPermissionState internal constructor(
    hasPermission: Boolean,
    channelEnabled: Boolean,
    private val onRequestPermission: () -> Unit,
    private val onOpenAppSettings: () -> Unit,
    private val onOpenChannelSettings: () -> Unit,
) {
    var hasPermission: Boolean by mutableStateOf(hasPermission)
        internal set

    var channelEnabled: Boolean by mutableStateOf(channelEnabled)
        internal set

    val canPost: Boolean
        get() = hasPermission && channelEnabled

    fun requestPermission() = onRequestPermission()

    fun openAppSettings() = onOpenAppSettings()

    fun openChannelSettings() = onOpenChannelSettings()
}

/**
 * Remembers notification permission and optional channel status, auto-refreshing on `ON_RESUME`
 * so changes made in Android Settings take effect immediately when the user returns.
 */
@Composable
fun rememberNotificationPermissionState(
    channelId: String? = null,
    onPermissionResult: (Boolean) -> Unit = {},
): NotificationPermissionState {
    val context = LocalContext.current
    val currentOnResult = remember { mutableStateOf(onPermissionResult) }.apply {
        value = onPermissionResult
    }

    val requestActionHolder = remember { mutableStateOf({}) }
    val state = remember(context, channelId) {
        NotificationPermissionState(
            hasPermission = checkNotificationPermission(context),
            channelEnabled = checkChannelEnabled(context = context, channelId = channelId),
            onRequestPermission = { requestActionHolder.value() },
            onOpenAppSettings = {
                context.startActivity(NotificationSettingsIntents.appNotificationSettingsIntent(context))
            },
            onOpenChannelSettings = {
                val intent = if (channelId != null) {
                    NotificationSettingsIntents.channelNotificationSettingsIntent(
                        context = context,
                        channelId = channelId,
                    )
                } else {
                    NotificationSettingsIntents.appNotificationSettingsIntent(context)
                }
                context.startActivity(intent)
            },
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val effectiveGranted = granted && checkNotificationPermission(context)
        state.hasPermission = effectiveGranted
        state.channelEnabled = checkChannelEnabled(context = context, channelId = channelId)
        currentOnResult.value(effectiveGranted)
    }

    requestActionHolder.value = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !checkNotificationPermission(context)) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivity(NotificationSettingsIntents.appNotificationSettingsIntent(context))
        }
    }

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        state.hasPermission = checkNotificationPermission(context)
        state.channelEnabled = checkChannelEnabled(context = context, channelId = channelId)
    }

    return state
}

/**
 * Reusable reminder toggle for `SettingsSection`. Automatically requests `POST_NOTIFICATIONS`
 * when enabling on Android 13+, and renders a one-tap settings action when permission is denied
 * or the notification channel is muted.
 */
@Composable
fun NotificationReminderRows(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    channelId: String? = null,
    enabled: Boolean = true,
) {
    var pendingEnableAfterGrant by remember { mutableStateOf(false) }
    val permissionState = rememberNotificationPermissionState(
        channelId = channelId,
        onPermissionResult = { granted ->
            if (pendingEnableAfterGrant) {
                pendingEnableAfterGrant = false
                if (granted) {
                    onCheckedChange(true)
                }
            }
        },
    )

    val effectiveSummary = when {
        checked && !permissionState.hasPermission ->
            stringResource(R.string.stillswarm_notifications_permission_denied)
        checked && !permissionState.channelEnabled ->
            stringResource(R.string.stillswarm_notifications_channel_muted)
        else -> summary
    }

    SettingsSwitchRow(
        title = title,
        checked = checked,
        onCheckedChange = { wantEnabled ->
            if (wantEnabled && !permissionState.hasPermission) {
                pendingEnableAfterGrant = true
                permissionState.requestPermission()
            } else {
                pendingEnableAfterGrant = false
                onCheckedChange(wantEnabled)
            }
        },
        modifier = modifier,
        summary = effectiveSummary,
        enabled = enabled,
    )

    if (checked && !permissionState.canPost) {
        SettingsActionRow(
            title = stringResource(R.string.stillswarm_notifications_open_settings),
            onClick = {
                if (!permissionState.hasPermission) {
                    permissionState.openAppSettings()
                } else {
                    permissionState.openChannelSettings()
                }
            },
            summary = stringResource(R.string.stillswarm_notifications_open_settings_summary),
        )
    }
}

private fun checkNotificationPermission(context: Context): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun checkChannelEnabled(
    context: Context,
    channelId: String?,
): Boolean {
    if (channelId == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
    val channel = manager.getNotificationChannel(channelId) ?: return true
    return channel.importance != NotificationManager.IMPORTANCE_NONE
}
