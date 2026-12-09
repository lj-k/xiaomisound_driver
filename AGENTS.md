# XiaomiRadio (小爱收音机) — Android 项目 AI 代理指南

## 项目概述
一个基于 Android Kotlin 的网络收音机应用，支持：
- 网络电台源管理（Radio Browser API）
- 本地播放（ExoPlayer / Media3）
- 小米 IoT 音箱播放（自研 MiIO UDP 协议）
- 定时播放调度（AlarmManager）
- 房间数据库持久化

## 构建要求
- Android Gradle Plugin: 8.2.2
- Kotlin: 1.9.22
- compileSdk: 34, minSdk: 24, targetSdk: 34
- JDK: 17

## 架构模式
- MVVM + Room + Coroutines
- 三模块分层：Entity → DAO → Repository → ViewModel → UI
- 独立实现 MiIO UDP 协议（无需 MiIO github 依赖）
- 无 Compose，使用 ViewBinding + Material Components

## 关键技术点
1. **MiIO 协议**：UDP + AES-CBC 加密，端口 54321，0x2131 magic hello
2. **设备发现**：NsdManager `_miio._udp` service type
3. **播放**：统一 RadioPlayer 类，LOCAL / SPEAKER 双模式切换
4. **调度**：AlarmManager.setAlarmClock + BroadcastReceiver

## 目录约定
```
app/src/main/java/com/radio/xiaomiapp/
├── data/          # Entity + DAO + Repository
├── discovery/     # NsdManager 设备发现
├── xiaomi/        # MiIOClient UDP 协议实现
├── player/        # RadioPlayer + PlaybackService
├── network/       # RadioSourceFetcher + PlaylistParser
├── scheduler/     # ScheduleScheduler + Receivers
└── ui/            # Activity + Fragment + ViewModel
```

## 依赖清单（见 app/build.gradle.kts）
- androidx.core:core-ktx:1.12.0
- androidx.appcompat:appcompat:1.6.1
- androidx.lifecycle:lifecycle-*-ktx:2.7.0
- androidx.room:room-*:2.6.1
- androidx.media3:media3-exoplayer:1.2.1
- androidx.recyclerview:recyclerview:1.3.2
- com.squareup.okhttp3:okhttp:4.12.0
- com.google.code.gson:gson:2.10.1
- com.google.android.material:material:1.11.0
- androidx.work:work-runtime-ktx:2.9.0
- org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3

## 禁止事项
- 禁止引入 Jetpack Compose（使用传统 View）
- 禁止引入 jmdns（使用 NsdManager）
- 禁止引入 MiIO GitHub 依赖（自研实现）
- 禁止引入 Glide/Picasso（暂不加载图片）
- 禁止引入 Google Play Services
