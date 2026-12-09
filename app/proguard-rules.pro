# ProGuard rules for XiaomiRadio
# version: 0.0.1

-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature

# Room
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }

# Retrofit
-keepattributes Exceptions, InnerClasses, Signature, Throwable, *JavascriptInterface*
-dontwarn retrofit2.**
-keep class retrofit2.** { *; }
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.stream.** { *; }

# ExoPlayer / Media3
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# MiIO (assume it's well-obfuscated)
-keep class com.github.nicklockwood.miio.** { *; }
-dontwarn com.github.nicklockwood.miio.**

# jMDNS
-dontwarn javax.jmdns.**
-keep class javax.jmdns.** { *; }

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# Application classes
-keep class com.radio.xiaomiapp.** { *; }
