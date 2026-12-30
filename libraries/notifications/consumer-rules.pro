# Keep internal kotlinx.serialization records used for DataStore schedule persistence.
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredNotificationRecord { *; }
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredNotificationRecord$$serializer { *; }
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredNotificationContent { *; }
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredNotificationContent$$serializer { *; }
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredTrigger { *; }
-keep,allowobfuscation class com.stillswarm.base.notifications.internal.StoredTrigger$$serializer { *; }

# Keep internal WorkManager CoroutineWorker instantiated by reflection.
-keep class com.stillswarm.base.notifications.internal.NotificationDeliveryWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
