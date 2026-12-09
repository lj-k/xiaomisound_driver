# ============================================================
# XiaomiRadio ProGuard / R8 规则
# ============================================================
# 策略：默认激进压缩（minifyEnabled=true, shrinkResources=true），
#       只保留反射/序列化/多态必需的类，其余全砍。
# ============================================================

# ---- 调试信息（可选保留，线上发布建议去掉） ----
# -keepattributes SourceFile,LineNumberTable
# -keepattributes RuntimeVisibleAnnotations

# ---- 通用：反射用到的注解和泛型 ----
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# ============================================================
# 1. Room —— 必须保留 Entity/Dao/Database 类结构（Room 编译时 + 运行时反射）
# ============================================================
-keep class com.radio.xiaomiapp.data.entity.** { *; }
-keep class com.radio.xiaomiapp.data.dao.** { *; }
-keep class com.radio.xiaomiapp.data.AppDatabase { *; }
-keep class com.radio.xiaomiapp.data.repository.** { *; }
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**
-dontwarn androidx.sqlite.**

# ============================================================
# 2. Gson —— 我们的 StationDto 虽然是 private，但 Gson 用反射
#    保留 toRadioSource() 所在类内部的字段
# ============================================================
-keepclassmembers class com.radio.xiaomiapp.network.RadioSourceFetcher** {
    <fields>;
    <methods>;
}

# ============================================================
# 3. MiIO —— 自研协议，字节操作类全保留
# ============================================================
-keep class com.radio.xiaomiapp.xiaomi.** { *; }

# ============================================================
# 4. Media3 (ExoPlayer) —— 我们用了 MediaSource/Player 等
#    R8 会自动清理未使用的 Renderer，但 Player 接口必须保留
# ============================================================
-keep class androidx.media3.common.** { *; }
-keep class androidx.media3.core.** { *; }
-dontwarn androidx.media3.**

# ============================================================
# 5. AndroidX / Material —— 框架类保留框架可见部分
#    R8 默认就会保留 AndroidManifest.xml 中注册的 Activity/Service/Receiver
# ============================================================
-keep class com.radio.xiaomiapp.**

# ============================================================
# 6. OkHttp / Okio —— 网络请求保留
# ============================================================
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# ============================================================
# 7. 协程 —— keep 关键状态机
# ============================================================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# ============================================================
# 8. NsdManager DeviceDiscovery —— Android 框架回调
# ============================================================
-keep class com.radio.xiaomiapp.discovery.DeviceDiscoveryManager** { *; }

# ============================================================
# 9. AlarmManager / BroadcastReceiver —— 系统组件 R8 自动保留
#    但我们的 ScheduleReceiver/BootReceiver 要保留入口
# ============================================================
-keep class com.radio.xiaomiapp.scheduler.** { *; }

# ============================================================
# 10. UI 层 ViewModel 反射 —— keep 构造函数
# ============================================================
-keepclassmembers class com.radio.xiaomiapp.ui.** {
    public <init>(...);
}
