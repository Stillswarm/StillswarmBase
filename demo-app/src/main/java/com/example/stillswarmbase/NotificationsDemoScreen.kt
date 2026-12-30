package com.example.stillswarmbase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.notifications.NotificationContent
import com.stillswarm.base.notifications.NotificationTrigger
import com.stillswarm.base.notifications.ScheduleResult
import com.stillswarm.base.notifications.ScheduledNotification
import com.stillswarm.base.shell.StillswarmAppShell
import com.stillswarm.base.shell.notifications.rememberNotificationPermissionState
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.StillswarmBaseTheme
import com.stillswarm.base.ui.components.AppBarIcon
import com.stillswarm.base.ui.components.AppTopBar
import com.stillswarm.base.ui.components.InlineButton
import com.stillswarm.base.ui.components.SuperButton
import kotlinx.coroutines.launch

@Composable
internal fun NotificationsDemoScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scheduler = (context as DemoApplication).notificationScheduler
    val scheduled by scheduler.observeScheduled().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Ready") }
    val permissionState = rememberNotificationPermissionState(
        channelId = DemoApplication.DEMO_NOTIFICATIONS_CHANNEL_ID,
        onPermissionResult = { granted ->
            status = if (granted) "Notification permission granted" else "Notification permission denied"
        },
    )

    StillswarmBaseTheme {
        StillswarmAppShell(
            topBar = {
                AppTopBar(
                    title = "Notifications demo",
                    navigation = AppBarIcon(
                        contentDescription = "Back",
                        onClick = onBack,
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                            )
                        },
                    ),
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.medium),
                verticalArrangement = Arrangement.spacedBy(Dimens.small),
            ) {
                Text(
                    text = "Permission: ${if (permissionState.hasPermission) "Granted" else "Denied"} • " +
                        "Channel: ${if (permissionState.channelEnabled) "Enabled" else "Muted"} • " +
                        "Exact alarms: ${if (scheduler.canScheduleExactAlarms()) "Allowed" else "Inexact fallback"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!permissionState.canPost) {
                    SuperButton(
                        text = if (!permissionState.hasPermission) "Request permission" else "Open channel settings",
                        onClick = {
                            if (!permissionState.hasPermission) {
                                permissionState.requestPermission()
                            } else {
                                permissionState.openChannelSettings()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                InlineButton(
                    text = "Post notification now",
                    onClick = {
                        val posted = scheduler.postNow(
                            id = "demo_immediate",
                            content = NotificationContent(
                                channelId = DemoApplication.DEMO_NOTIFICATIONS_CHANNEL_ID,
                                title = "Hello from Stillswarm Base",
                                body = "Tap to open the sample entry via validated deep link.",
                                deepLinkUri = "stillswarm-demo://app/entry/sample-entry",
                            ),
                        )
                        status = if (posted) "Posted immediately" else "Skipped (permission or channel disabled)"
                    },
                )
                InlineButton(
                    text = "Schedule one-off (+15s AlarmManager)",
                    onClick = {
                        scope.launch {
                            val result = scheduler.schedule(
                                ScheduledNotification(
                                    id = "demo_one_off",
                                    content = NotificationContent(
                                        channelId = DemoApplication.DEMO_NOTIFICATIONS_CHANNEL_ID,
                                        title = "One-off alarm fired",
                                        body = "Scheduled 15 seconds ahead via AlarmManager.",
                                        deepLinkUri = "stillswarm-demo://app/entry/sample-entry",
                                    ),
                                    trigger = NotificationTrigger.AtTime(
                                        triggerAtMillis = System.currentTimeMillis() + ONE_OFF_DELAY_MILLIS,
                                    ),
                                ),
                            )
                            status = formatScheduleResult(prefix = "One-off", result = result)
                        }
                    },
                )
                InlineButton(
                    text = "Schedule daily 9:00 AM (WallClock)",
                    onClick = {
                        scope.launch {
                            val result = scheduler.schedule(
                                ScheduledNotification(
                                    id = "demo_daily",
                                    content = NotificationContent(
                                        channelId = DemoApplication.DEMO_NOTIFICATIONS_CHANNEL_ID,
                                        title = "Daily reminder",
                                        body = "DST-safe wall-clock reminder at 9:00 AM.",
                                        deepLinkUri = "stillswarm-demo://app/gallery",
                                    ),
                                    trigger = NotificationTrigger.WallClock(
                                        hour = 9,
                                        minute = 0,
                                    ),
                                ),
                            )
                            status = formatScheduleResult(prefix = "Daily", result = result)
                        }
                    },
                )
                InlineButton(
                    text = "Schedule periodic (15m WorkManager)",
                    onClick = {
                        scope.launch {
                            val result = scheduler.schedule(
                                ScheduledNotification(
                                    id = "demo_periodic",
                                    content = NotificationContent(
                                        channelId = DemoApplication.DEMO_NOTIFICATIONS_CHANNEL_ID,
                                        title = "Periodic reminder",
                                        body = "Delivered via WorkManager.",
                                    ),
                                    trigger = NotificationTrigger.Periodic(intervalMinutes = 15L),
                                ),
                            )
                            status = formatScheduleResult(prefix = "Periodic", result = result)
                        }
                    },
                )
                InlineButton(
                    text = "Cancel all scheduled",
                    onClick = {
                        scope.launch {
                            scheduler.cancelAll()
                            status = "Cancelled all scheduled notifications"
                        }
                    },
                )
                Text(
                    text = "Scheduled (${scheduled.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (scheduled.isEmpty()) {
                    Text(
                        text = "No scheduled notifications.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    scheduled.forEach { item ->
                        Text(
                            text = "• ${item.id}: ${item.trigger::class.simpleName}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

private fun formatScheduleResult(
    prefix: String,
    result: ScheduleResult,
): String =
    when (result) {
        is ScheduleResult.Scheduled -> "$prefix scheduled (exact=${result.usedExactAlarm})"
        is ScheduleResult.Invalid -> "$prefix invalid: ${result.reason}"
    }

private const val ONE_OFF_DELAY_MILLIS = 15_000L
