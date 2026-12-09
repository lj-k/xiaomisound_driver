# Changelog

> 版本号：0.0.1

## 0.0.1 (2026-12-09)
### 新增功能
- 初始化Android项目结构（Kotlin + Gradle 8.5 + Room）
- 创建android-dev开发分支
- 搭建Room数据库（radio_sources, speaker_devices, schedule_tasks三张表）
- 实现局域网小爱音箱自动发现（Android NsdManager mDNS）
- 实现MiIO协议客户端（UDP握手、AES-CBC加密、play_url/stop/set_volume方法）
- 实现统一播放器（本地Media3 ExoPlayer + 小爱音箱MiIO播放）
- 实现前台播放服务（PlaybackService + 通知栏控制）
- 实现音频源在线获取（Radio Browser API、SHOUTcast API）
- 实现播放列表解析（m3u/m3u8/pls格式）
- 实现批量连接可行性检测
- 实现定时播放调度（AlarmManager + BootReceiver）
- 实现底部三标签导航UI（音频源/播放器/定时）
- 创建完整ViewModel层和Adapter层
- 添加Material Components主题（小米橙色主色调）

### Release 构建
- 构建工具链：Gradle 8.5 + AGP 8.2.2 + Kotlin 1.9.22
- 目标SDK：34 (Android 14)
- 最低SDK：24 (Android 7.0)
- Release APK大小：8.0MB
- 签名：RSA 2048-bit（自签名）
- 构建配置：minifyEnabled=false, shrinkResources=false
- 输出路径：app/build/outputs/apk/release/app-release.apk

### 构建过程修复
- 解决外部依赖解析问题（javax.jmdns、MiIO、Glide、kotlinx-coroutines-play-services），移除不可用库改用自研实现
- 解决Kotlin DSL Properties引用问题
- 解决Material Components OnItemSelectedListener接口引用问题
- 解决ConstraintLayout NotSibling约束问题
- 解决Kotlin Flow.observe()不存在问题，改用lifecycleScope + collectLatest
- 解决Compose Runtime缺失问题，移除Compose feature
- 优化Gradle内存配置（-Xmx1024m, --max-workers=1）适配沙箱环境

### 已知限制
- MiIO Token需用户手动填写，暂无自动获取方案
- 首次运行需授予位置/附近设备/通知权限
- Android 12+需在系统设置中允许"精确闹钟"权限
- Release版本未启用ProGuard/R8代码收缩（构建环境限制）
