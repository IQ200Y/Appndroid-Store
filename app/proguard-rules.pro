# -----------------------------------------------------------------------------
# General
# -----------------------------------------------------------------------------
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations

# -----------------------------------------------------------------------------
# Xposed hook entry points (W7) and Xposed API surface.
# The hook class is loaded reflectively by the Xposed framework.
# -----------------------------------------------------------------------------
-keep class com.ios27.appstore.xposed.** { *; }
-keep class de.robv.android.xposed.** { *; }
-keepclasseswithmembers class * {
    public static void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage$LoadPackageParam);
}
-keepclassmembers class * {
    @de.robv.android.xposed.* *;
}
-dontwarn de.robv.android.xposed.**

# -----------------------------------------------------------------------------
# WorkManager background workers & App components
# -----------------------------------------------------------------------------
-keep class com.ios27.appstore.data.sync.** { *; }
-keep class com.ios27.appstore.data.updates.** { *; }
-keep class com.ios27.appstore.data.settings.** { *; }
-keep class com.ios27.appstore.data.repository.AppUpdateItem { *; }
-keep class com.ios27.appstore.notifications.AutoUpdateWorker { *; }
-keep class com.ios27.appstore.notifications.UpdateNotificationWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(...);
}

# -----------------------------------------------------------------------------
# Room (entities, databases, DAOs, type converters, generated implementation)
# -----------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Database interface * { *; }
-keep class **_Impl { *; }
-keep class **_Impl$* { *; }
-dontwarn androidx.room.paging.**

# -----------------------------------------------------------------------------
# Retrofit + Gson + TypeToken data models (W2). Field names must survive for JSON mapping.
# -----------------------------------------------------------------------------
-keep class com.ios27.appstore.data.model.** { *; }
-keep class com.ios27.appstore.data.remote.** { *; }
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.TypeAdapter { *; }
-keep class * implements com.google.gson.TypeAdapterFactory { *; }
-keep class * implements com.google.gson.JsonSerializer { *; }
-keep class * implements com.google.gson.JsonDeserializer { *; }
-keep,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}
-keep class retrofit2.** { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# -----------------------------------------------------------------------------
# Google Play gplayapi / ProtobufLite / Kotlinx Serialization (Play HTML & API)
# -----------------------------------------------------------------------------
-keep class com.aurora.gplayapi.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-keep,includedescriptorclasses class com.aurora.gplayapi.**$$serializer { *; }
-keepclassmembers class com.aurora.gplayapi.** {
    *** Companion;
}
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keepclasseswithmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keep class kotlinx.serialization.KSerializer { *; }
-dontwarn com.aurora.gplayapi.**
-dontwarn org.jsoup.**
-dontwarn kotlinx.serialization.**

# -----------------------------------------------------------------------------
# Coil image loading & Palette
# -----------------------------------------------------------------------------
-keep class coil.** { *; }
-keep interface coil.** { *; }
-dontwarn coil.**

# -----------------------------------------------------------------------------
# Backdrop (Kyant0) & Haze optical refraction
# -----------------------------------------------------------------------------
-keep class com.kyant.backdrop.** { *; }
-keep interface com.kyant.backdrop.** { *; }
-keep class dev.chrisbanes.haze.** { *; }
-dontwarn com.kyant.backdrop.**
-dontwarn dev.chrisbanes.haze.**

# -----------------------------------------------------------------------------
# Compose runtime stability annotations, Coroutines, libsu, and Shizuku AIDL
# -----------------------------------------------------------------------------
-keep @androidx.compose.runtime.Immutable class * { *; }
-keep @androidx.compose.runtime.Stable class * { *; }
-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**
-keep class com.topjohnwu.superuser.** { *; }
-keep interface com.topjohnwu.superuser.** { *; }
-dontwarn com.topjohnwu.superuser.**
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep interface moe.shizuku.** { *; }
-keep class com.ios27.appstore.installer.root.ShizukuInstallUserService { *; }
-keep class com.ios27.appstore.installer.root.IShellInstallService** { *; }
-keep class com.ios27.appstore.installer.root.IShellProgressCallback** { *; }
-keep class com.ios27.appstore.ui.components.EmailCaptureBridge { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**

# -----------------------------------------------------------------------------
# v2.1.0 Repositories, GitHub Releases, Version History, Updates & Backup
# -----------------------------------------------------------------------------
-keep class com.ios27.appstore.data.repos.** { *; }
-keep interface com.ios27.appstore.data.repos.** { *; }
-keep class com.ios27.appstore.data.updates.** { *; }
-keep class com.ios27.appstore.data.settings.** { *; }
-keep class com.ios27.appstore.data.availability.** { *; }
-keep class com.ios27.appstore.data.local.** { *; }
-keep class com.ios27.appstore.data.repository.AppUpdateItem { *; }
-keep class com.ios27.appstore.installer.root.ApkCompatibilityValidator** { *; }
-keep class com.ios27.appstore.notifications.AutoUpdateWorker { *; }
-keep class com.ios27.appstore.notifications.UpdateNotificationWorker { *; }
-keep class com.ios27.appstore.notifications.SmartRecommendationWorker { *; }
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(...);
}

# -----------------------------------------------------------------------------
# Protobuf, Gson @SerializedName, AIDL/Binder, Media3, Security Crypto & ML Kit
# -----------------------------------------------------------------------------
-keep class com.google.protobuf.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class * implements android.os.IInterface { *; }
-keep class * extends android.os.Binder { *; }
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# -----------------------------------------------------------------------------
# Strip verbose debug logging in Release builds (keep Log.w and Log.e intact)
# -----------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
