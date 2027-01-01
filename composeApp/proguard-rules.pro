# PebbleKit 2
-keep class io.rebble.pebblekit2.** { *; }
-keep interface io.rebble.pebblekit2.** { *; }
-dontwarn io.rebble.pebblekit2.**

# Kotlin Runtime
-dontwarn kotlin.jvm.JvmExposeBoxed
-dontwarn kotlin.jvm.internal.BoxingConstructorMarker
-dontwarn kotlin.time.**

# Osmdroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Kotlin Serialization
-keepclassmembers class ** {
    @kotlinx.serialization.SerialName <fields>;
}

# Health Connect
-keep class androidx.health.connect.** { *; }
-dontwarn androidx.health.connect.**

# Compose Resources & App Classes
-keep class hag1987haaa.pebble.iron.** { *; }
-dontwarn android.app.appfunctions.**
-dontwarn android.app.appsearch.**

# WorkManager, Room & App Startup (prevent R8 full mode from stripping reflective constructors)
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * implements androidx.startup.Initializer {
    <init>();
}
