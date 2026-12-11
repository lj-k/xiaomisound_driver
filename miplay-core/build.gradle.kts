// miplay-core/build.gradle.kts
// 版本：0.1.7
// 直接引用 third_party/miplayforwindows 的上游源码，构建时同步到 build 目录，
// 避免复制代码；App PCM 注入与捕获 shim 放在 src/main/java。
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.radio.xiaomiapp.miplaycore"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("generated/miplay"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val upstream = rootProject.file(
    "third_party/miplayforwindows/android/app/src/main/java/com/suitius/dlnacast"
)

val syncMiPlaySources = tasks.register<Sync>("syncMiPlaySources") {
    from(upstream.resolve("miplay")) { into("com/suitius/dlnacast/miplay") }
    from(upstream.resolve("network/MiPlayMdnsDiscovery.kt")) {
        into("com/suitius/dlnacast/network")
    }
    from(upstream.resolve("audio/AudioChannelRoute.kt")) { into("com/suitius/dlnacast/audio") }
    from(upstream.resolve("audio/PcmFrameBuffer.kt")) { into("com/suitius/dlnacast/audio") }
    from(upstream.resolve("model/DlnaRenderer.kt")) { into("com/suitius/dlnacast/model") }
    from(upstream.resolve("service/CastSession.kt")) { into("com/suitius/dlnacast/service") }
    into(layout.buildDirectory.dir("generated/miplay"))
}

tasks.named("preBuild").configure { dependsOn(syncMiPlaySources) }

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
