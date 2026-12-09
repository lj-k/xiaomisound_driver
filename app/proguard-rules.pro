# Keep line numbers for debugging
-keepattributes SourceFile,LineNumberTable

# Keep our domain classes for Room / MiIO reflection safety
-keep class com.radio.xiaomiapp.** { *; }

# Room
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Media3
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Gson
-keepattributes Signature
-keepattributes *Annotation*
