# =========================================================================
# Veiny Tank ("Жилистый Танк") R8 / ProGuard Hardening Rules (Part E)
# Note: Internal helper classes (e.g. ApkIntegrityGuard, ResilientNetwork)
# are intentionally NOT kept by name so R8 obfuscates them in release APKs.
# =========================================================================

-repackageclasses 'o'
-allowaccessmodification
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve JavascriptInterface methods & bridge class for WebView <-> Kotlin
-keepattributes JavascriptInterface,*Annotation*,Signature,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.example.WebAppInterface {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.example.WebAppInterface {
    <init>(...);
    @android.webkit.JavascriptInterface <methods>;
}

# Android Manifest entry points (Application, Activities, Services, Receivers, TileService)
-keep class com.example.TankApp { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.IncomingCallActivity { *; }
-keep class com.example.NativePvtActivity { *; }
-keep class com.example.VikaCallService { *; }
-keep class com.example.WorkoutTimerService { *; }
-keep class com.example.VaultCryptoService { *; }
-keep class com.example.WaterTileService { *; }
-keep class com.example.TankAccessibilityService { *; }
-keep class com.example.TankNotificationListener { *; }
-keep class com.example.TankAutomationReceiver { *; }
-keep class com.example.TankAlarmReceiver { *; }
-keep class com.example.RewardViewerActivity { *; }
-keep class com.example.CoachQuickReplyActivity { *; }
-keep class com.example.CoachReplyReceiver { *; }
-keep class com.example.TankBootReceiver { *; }

# Keep AndroidX / Compose / Coroutines essentials cleanly
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Fix startup crash in Release APK (R8 full mode + work-runtime 2.7.0 / room-runtime 2.2.5):
# room-runtime-2.2.5 consumer rule omits `<init>()`, so R8 strips WorkDatabase_Impl.<init>()
# causing InitializationProvider -> "Failed to create an instance of androidx.work.impl.WorkDatabase"
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
    <init>();
}
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.impl.model.** { *; }
-keep class androidx.work.impl.WorkManagerImpl { *; }
-dontwarn androidx.room.**
-dontwarn androidx.work.**

# OkHttp / Okio optional platform & Conscrypt transitive references
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# Google ML Kit (on-device Vision, Barcode, Text, Pose Detection)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.play.core.**
-dontwarn com.google.errorprone.**
-dontwarn com.google.j2objc.annotations.**
