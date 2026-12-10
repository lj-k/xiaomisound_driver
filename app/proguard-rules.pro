# Media3 / ExoPlayer
-dontwarn androidx.media3.**
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin metadata
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keepclassmembers class kotlin.Metadata { public <methods>; }

# 保留数据实体字段名（JSON/反射场景）
-keepclassmembers class com.radio.xiaomiapp.data.entity.** { *; }
-keepclassmembers class com.radio.xiaomiapp.core.model.** { *; }
