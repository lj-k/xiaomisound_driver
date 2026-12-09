// Top-level build file —— XiaomiSoundDriver 构建链
plugins {
    // AGP 8.7.3 正式支持 compileSdk 36 (Android 16 / HyperOS 3)
    id("com.android.application") version "8.7.3" apply false
    // Kotlin 2.0.21 —— Room 2.6.1 / KSP 2.0.21 稳定配合
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // KSP 2.0.21-1.0.28 —— Room KAPT 替代，与 Kotlin 2.0.21 精确匹配
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}
