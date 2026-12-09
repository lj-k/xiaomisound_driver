# 小爱收音机 · Changelog

## v0.0.1 (2025-12-09)

### 新增

- **完整工程**：settings.gradle.kts / build.gradle.kts / gradle.properties / gradle-wrapper.properties / AndroidManifest.xml / proguard-rules.pro
- **架构**：MVVM + Room + Coroutines + Material Components DayNight DarkActionBar 主题
- **数据层**：Room 数据库 v1（radio_sources / speaker_devices / schedule_tasks）+ 三个 DAO + 三个 Repository
- **网络**：OkHttp + Radio Browser API 热门/中国/Tag 拉取；M3U/M3U8/PLS/URL 列表 播放列表解析
- **播放**：统一 RadioPlayer（LOCAL ExoPlayer / SPEAKER MiIO UDP 双模式）；前台 PlaybackService
- **MiIO 协议**：自研 UDP + AES-CBC/PKCS5Padding 最小实现（hello 握手、play_url、stop、volume）
- **设备发现**：NsdManager `_miio._udp` 服务发现 + callbackFlow
- **定时**：AlarmManager.setAlarmClock 调度（一次/每日/工作日/周末/自定义）；ScheduleReceiver / BootReceiver 链式重挂
- **UI**：MainActivity BottomNavigation 三 Tab（Sources / Player / Schedule）+ 对应 Fragment + ViewModel + Adapter
- **资源**：values/strings.xml 中文本地化；mi_orange 主题色 + Material Components 基础样式；所有 XML layouts + menus + drawables + adaptive icon

### 约束

- 无 Compose / 无 jmdns / 无 MiIO GitHub 依赖 / 无 Glide / 无 Play Services
- Room exportSchema = false + fallbackToDestructiveMigration（初期迭代）

### 待完善

- 更多设备 Token 自动发现
- 播放进度 UI / MediaSession 集成
- MIUI 后台保活优化
- ProGuard 精细规则
