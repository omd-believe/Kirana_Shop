# OMD Kirana ProGuard rules
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep class com.omdkirana.app.core.database.entity.** { *; }
-keep class com.omdkirana.app.core.domain.TopProductSummary { *; }
-keep class com.omdkirana.app.sync.SyncWorker { *; }

# Strip verbose and debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
