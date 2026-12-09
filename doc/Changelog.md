# Changelog

> 版本号：0.0.1

## 0.0.1 (2026-12-09)
### 新增功能
- 初始化Android项目结构（Kotlin + Gradle 8.5）
- 创建android-dev开发分支
- 搭建Room数据库（radio_sources, speaker_devices, schedule_tasks三张表）
- 实现局域网小爱音箱自动发现（Android NsdManager mDNS _miio._udp 服务发现）
- 实现MiIO协议客户端（UDP握手、AES-CBC加密、play_url/stop/set_volume方法）
- 实现统一播放器（本地Media3 ExoPlayer + 小爱音箱MiIO播放）
- 实现前台播放服务（PlaybackService + 通知栏控制）
- 实现音频源在线获取（Radio Browser API、SHOUTcast API）
- 实现播放列表解析（m3u/m3u8/pls格式）
- 实现批量连接可行性检测（HEAD请求测试）
- 实现定时播放（AlarmManager精确闹钟，支持单次/每天/工作日/周末/自定义）
- 实现开机自启动定时任务恢复
- 实现底部三标签导航UI（音频源、播放器、定时）
- 创建完整的ViewModel层（SourcesViewModel、PlayerViewModel、ScheduleViewModel）
- 添加Material Components主题（小米橙色主色调）
- 实现Room DAO + Repository数据层
- 添加ProGuard规则配置

### 已知问题
- MiIO Token需用户手动填写，暂无自动获取方案
- UI实现为基础框架，需要完善交互细节
- 定时任务的音频源和设备选择器需要对接真实数据
- 设备发现Activity为占位实现

### 文件结构
```
/workspace/
├── AGENTS.md                          # AI开发规则
├── build.gradle.kts                   # 根级Gradle
├── settings.gradle.kts               # 项目设置
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── doc/
│   ├── 原始需求文档.md                 # v0.0.1
│   ├── 开发文档.md                     # v0.0.1
│   └── Changelog.md                    # v0.0.1
├── userinput/                         # 用户输入存档目录
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/radio/xiaomiapp/
        │   ├── RadioApplication.kt
        │   ├── data/{dao,entity,repository}/*.kt
        │   ├── discovery/DeviceDiscoveryManager.kt
        │   ├── xiaomi/MiIOClient.kt
        │   ├── player/{RadioPlayer.kt, PlaybackService.kt}
        │   ├── network/{RadioSourceFetcher.kt, PlaylistParser.kt}
        │   ├── scheduler/{ScheduleScheduler.kt, ScheduleReceiver.kt, BootReceiver.kt}
        │   └── ui/{MainActivity.kt, *ViewModel.kt, sources/ player/ schedule/ devices/}
        └── res/
            ├── layout/*.xml
            ├── values/{strings.xml, colors.xml, themes.xml}
            ├── values-night/colors.xml
            ├── drawable/*.xml
            ├── menu/*.xml
            └── mipmap-anydpi-v26/ic_launcher*.xml
```
