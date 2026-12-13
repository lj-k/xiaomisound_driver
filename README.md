# 小爱音箱驱动器 XiaomisoundDriver

> 版本：0.3.0

Android 音频源驱动器：手机选台，小爱音箱出声。不止网络电台，也支持各类网络音频流。

## 功能

- **音频源**：内置 12 个数据源——Radio Browser 中文、Radio Browser 全球/多语言/多风格、Icecast 目录、SomaFM、Radio Paradise、OnlyHit、Radio Swiss、WangRoyal、Pudone、RadioBunny、FM365、AiFM；支持手动添加与每日自动更新。
- **筛选**：地区、语言、风格、连接状态、来源 5 维筛选 + 收藏 + 搜索；选项显示匹配计数、随结果动态变化、多语言拆分为独立选项。
- **播放**：本地 ExoPlayer，或通过 DLNA/UPnP、小米妙播在小爱音箱播放；支持多设备矩阵播放，本地/妙播可按设备选择左/右/混合声道；自动发现局域网音箱（SSDP + mDNS + UDP 54321），内置多客户端 HTTP 中继，无需小米账号与 Token。
- **定时**：起止时间、音频源、输出设备、重复规则、音量；开始前 2 分钟静音预缓冲；精确闹钟并可降级；开机/升级/授权变化后自动恢复；桌面小组件可直接打开预填的定时新建窗口。
- **其他**：运行日志与一键导出（含崩溃记录、重启后保留）、澎湃OS 焦点通知（可降级）、桌面小组件（4x1 / 2x2 两个 Provider，支持续播与定时入口）、Android 16（API 36）。

## 下载

前往 [GitHub Releases](https://github.com/lj-k/xiaomisound_driver/releases) 下载最新签名 APK。

## 构建

```bash
export JAVA_HOME=<JDK17>
export ANDROID_HOME=<Android SDK 36>
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

- Gradle 8.14.6 / AGP 8.13.2 / Kotlin 2.2.0
- compileSdk = targetSdk = 36，minSdk = 24
- Release 启用 R8 与资源收缩

## 文档

- [开发文档](doc/开发文档.md)
- [Changelog](doc/Changelog.md)
- [需求文档](doc/原始需求文档.md)
- [重构方案与评审](doc/refactor/)

## 已知限制

- DLNA 需在小爱音箱 App 中开启“DLNA 音乐播放”；部分型号不支持。
- HLS 流自动回退手机本地播放。
- AiFM 页面未提供可解析公开数据，回退 Radio Browser 中文源并明确标注。
- SHOUTcast 公共 API 已 404，当前由 Icecast/SomaFM/全球 Radio Browser 替代。
- 覆盖安装需与旧版相同签名。
