# 小爱收音机 XiaomiRadio

> 版本：0.1.0

Android 网络收音机：手机选台，小爱音箱出声。

## 功能

- **电台源**：内置 Radio Browser 与 5 个站点数据源（WangRoyal / Pudone / RadioBunny / FM365 / AiFM），支持手动添加；按地区、语言、风格、连接状态、来源筛选，收藏与搜索；批量检测连接状态。
- **播放**：本地 ExoPlayer 播放，或通过 DLNA/UPnP 在小爱音箱播放；自动发现局域网音箱（SSDP + mDNS + UDP 54321），内置局域网 HTTP 中继，无需小米账号与 Token。
- **定时**：起止时间、电台、输出设备、重复规则、音量；精确闹钟并可降级；开机/升级后自动恢复。
- **其他**：运行日志与一键导出、澎湃OS 焦点通知（可降级）、桌面小组件（4x1 / 2x2 两个 Provider）、Android 16（API 36）。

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
- Release 启用 R8 与资源收缩，APK 约 3.1MB

## 文档

- [开发文档](doc/开发文档.md)
- [Changelog](doc/Changelog.md)
- [需求文档](doc/原始需求文档.md)
- [重构方案与评审](doc/refactor/)

## 已知限制

- DLNA 需在小爱音箱 App 中开启“DLNA 音乐播放”；部分型号不支持。
- HLS 流自动回退手机本地播放。
- AiFM 页面未提供可解析公开数据，回退 Radio Browser 中文源并明确标注。
- 覆盖安装需与旧版相同签名。
