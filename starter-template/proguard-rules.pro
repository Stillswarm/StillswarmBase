# App-specific ProGuard / R8 keep rules. Foundation libraries ship their own consumer-rules.pro.

# Preserve source file names and line numbers for readable Crashlytics stack traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep kotlinx.serialization typed Navigation Compose route metadata under R8 full mode.
-keep @kotlinx.serialization.Serializable class ** implements com.stillswarm.base.navigation.Destination { *; }
-keepclassmembers class ** implements com.stillswarm.base.navigation.Destination {
    public static ** INSTANCE;
}
-keepclassmembers class **$Companion {
    public kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class **$serializer {
    *;
}
