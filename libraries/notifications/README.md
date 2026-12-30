# foundation-notifications

Artifact: `com.stillswarm.base:foundation-notifications:0.1.3`.

Vendor-free local notification channels, delivery, and unified `AlarmManager` + `WorkManager`
scheduling for Stillswarm shell apps. Push notifications (FCM) are deferred to a later milestone
and will reuse the same channel and poster pipeline.

## Setup

1. Initialize once in `Application.onCreate` and register your channels:

```kotlin
val notifications = StillswarmNotifications.initialize(
    context = this,
    config = AndroidNotificationConfig(
        defaultSmallIconResId = R.drawable.ic_stat_notification,
    ),
)
notifications.registerChannels(
    listOf(
        NotificationChannelSpec(
            id = "reminders",
            name = "Reminders",
            description = "Scheduled app reminders",
            importance = NotificationImportance.DEFAULT,
        ),
    ),
)
```

2. Exclude the device-local schedule DataStore from backup rules (`backup_rules.xml` and
`data_extraction_rules.xml`): `datastore/stillswarm_notifications.preferences_pb`.

3. Schedule or cancel by stable string ID:

```kotlin
notifications.schedule(
    ScheduledNotification(
        id = "daily_checkin",
        content = NotificationContent(
            channelId = "reminders",
            title = "Daily check-in",
            body = "Take a minute to review today's plan.",
            deepLinkUri = "stillswarm-app://app/home",
        ),
        trigger = NotificationTrigger.WallClock(
            hour = 9,
            minute = 0,
        ),
    ),
)
```

## Routing & Play Store Policy

- `NotificationTrigger.WallClock` uses single-shot chained `AlarmManager` alarms so DST and
  timezone changes stay accurate without `setRepeating` drift.
- `NotificationTrigger.AtTime(flexible = false)` uses `AlarmManager`; `flexible = true` uses
  `WorkManager`.
- `NotificationTrigger.Periodic` (minimum 15 minutes) uses `WorkManager`.
- The library manifest declares **only** `POST_NOTIFICATIONS` and `RECEIVE_BOOT_COMPLETED`.
  `AlarmManager` calls `setExactAndAllowWhileIdle` whenever the app holds exact-alarm permission
  (e.g. if the shell app declares `SCHEDULE_EXACT_ALARM` and the user grants it); otherwise it
  falls back gracefully to `setAndAllowWhileIdle`.

## Reboot & Permission Behaviour

- `NotificationAlarmReceiver` listens for `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`,
  `TIMEZONE_CHANGED`, `TIME_SET`, and `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`.
- Recurring `WallClock` schedules roll forward to the next upcoming slot (no missed-alarm spam).
- Missed one-off `AtTime` alarms fire once if within `missedGraceWindowMillis` (default 15 min)
  and are dropped otherwise.
- When notification permission is revoked or a channel is muted, posting is skipped cleanly while
  recurring schedules still advance to the next slot.

## Testing

Use `FakeNotificationScheduler` from `:testing` (`foundation-testing`) in ViewModel unit tests.
