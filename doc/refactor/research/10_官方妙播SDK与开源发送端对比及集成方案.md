# 10 官方妙播 SDK 与开源 MiPlay 发送端对比及 App 内直投方案

> 版本号：0.1.0  
> 日期：2026-12-11  
> 前提：用户确认已获得 `SUlTlUS/MiPlayForWindows`、`SUlTlUS/openMiPlay` 等仓库作者授权，可直接使用其代码。  
> 说明：作者授权解决代码版权问题；小米妙播协议、商标与小米服务条款仍由小米约束，商用/分发前建议保留书面授权并做合规确认。

## 1. 结论

**可以支持 App 内部直接投放。**  
`SUlTlUS/MiPlayForWindows` 的 Android 模块已经包含完整的 MiPlay 发送端 Kotlin 实现，包含发现、8899 控制、Safety 鉴权、反向 RTSP/WFD、AAC 编码、ADTS/MPEG-TS/RTP 封装、多音箱与音量控制。将其核心模块移植进本 App，即可做到：

- App 内扫描并列出 MiPlay 音箱；
- 选择具体音箱直接投放当前电台；
- 不依赖 DLNA；
- 不依赖小米开发者平台妙播权限；
- 支持播放/停止/音量/延迟调整；
- 可扩展到多台音箱。

需要替换的是“系统音频捕获”层：原项目用 `AudioPlaybackCapture` 捕获其他 App 的声音；本 App 应直接把 ExoPlayer 的 PCM 送给 MiPlay 编码器，从而支持 API 24+，也不需要 MediaProjection 授权或 Root。

## 2. 官方 SDK 与开源发送端的区别

| 维度 | 小米官方 `miplay-open-sdk` | 开源 MiPlay 发送端（MiPlayForWindows/OpenMiPlay） |
|------|---------------------------|---------------------------------------------------|
| 本质 | HyperOS 系统妙播服务的客户端 | App 内完整实现 MiPlay 私有协议栈 |
| 权限 | 需小米澎湃OS开发者平台注册、开通妙播能力、拿到 Maven 仓库 | 作者授权即可使用代码；无需小米平台权限 |
| 设备发现 | 系统服务完成 | App 自实现 mDNS：`_mi-connect._udp`、`_lyra-mdns._udp` |
| 连接/鉴权 | 系统完成 | App 实现 TCP 8899、Challenge、SafetyAuth、SafetyData |
| 媒体传输 | 系统把当前 MediaSession 音频投到设备 | App 编码 AAC → ADTS/MPEG-TS/RTP → 反向 RTSP/WFD |
| 可控性 | `openRoutePicker()` 打开系统选择器；无设备列表、无指定设备、无 URL 接口 | 可获取设备列表、指定设备、多设备、音量、暂停、延迟偏移 |
| 系统范围 | 基本仅 HyperOS 小米手机/平板 | 任意 Android；本 App 可直接喂 PCM，API 24+ |
| 兼容性 | 小米官方机型/固件，随系统更新维护 | LX06 固件 1.94.13 已实听；其他型号/固件需逐台验证 |
| 稳定性 | 高，系统级维护 | 中；依赖逆向协议，固件升级可能失效 |
| 代码量/体积 | 低（一个 SDK 调用） | 高（编码、RTSP、RTP、时钟、鉴权） |
| 维护责任 | 小米 | 本 App 自行维护 |
| 失败表现 | `openRoutePicker` 返回 -2（无权限） | 连接/鉴权/媒体阶段有明确状态，可逐段诊断 |
| 适合场景 | 快速获得系统级妙播体验 | 需要在 App 内直接投放、可控设备与音源 |

### 2.1 官方 SDK 的真实能力边界

官方文档的 API 是：

```java
MiplayAudioManager manager = new MiplayAudioManager(context, "ref");
manager.openRoutePicker();
```

它做的是“打开系统妙播设备选择器”，把当前 `MediaSession` 的媒体音频交给系统妙播服务。它**不提供**：

- 获取设备列表；
- 指定某个设备 ID；
- 传一个 URL 让音箱拉流；
- 读取/设置每台音箱音量；
- 自定义编码/延迟。

未在小米开发者平台开通妙播能力时，`openRoutePicker()` 返回 `-2`。公开文档中的 Maven 仓库地址是占位符，Maven Central/阿里云公共仓库均无该 artifact。

### 2.2 开源发送端的能力

以 `MiPlayForWindows/android/app/src/main/java/com/suitius/dlnacast/miplay/` 为核心：

- `MiPlayMdnsDiscovery`：mDNS 发现；
- `MiPlayControl`：8899 控制、鉴权、播放/暂停/音量；
- `MiPlayRtsp`：反向 RTSP、辅助连接、音频连接、UDP 时钟；
- `MiPlayAacEncoder` / `AndroidMiPlayAacCodec`：MediaCodec AAC-LC 48kHz 立体声；
- `MiPlayMediaPacketizer`：ADTS、MPEG-TS、RTP、MiPlay TCP 帧；
- `MiPlayAudioPipeline`：首包突发、21.333ms 稳态节奏、90kHz 时间戳；
- `MiPlayCastSession`：多音箱共享 AAC 时间线、动态加入、音量、延迟；
- `MiPlaySharedTimeOffset`：0–2000ms 发送端时间偏移。

这些正是 App 内直投所需的能力。

## 3. 接入本 App 的架构

### 3.1 统一投放协议扩展

在现有 `casting/` 模块中增加：

```kotlin
enum class CastProtocol { DLNA, AIRPLAY, MIIO, MIPLAY, SYSTEM_MIPLAY, BLUETOOTH, MIXPLAY }
```

- `MiPlayDiscovery`：新增 mDNS `_mi-connect._udp` / `_lyra-mdns._udp`，产出 `CastDevice(protocol=MIPLAY, host, id)`；
- `MiPlayCastController`：实现 `CastController`，负责连接、开始/停止、音量；
- `CastRouter`：`MIPLAY → MiPlayCastController`；
- `CastDiscovery`：把 MiPlay 设备与 DLNA/AirPlay 设备合并、按 IP 去重；
- UI：设备选择中显示“小米妙播（直连）”，与“系统小米妙播”“蓝牙”并列。

### 3.2 PCM 来源

原项目通过 `AudioPlaybackCapture` 捕获系统音频，这不适合本 App：

- 本 App 自己播放电台，不需要捕获其他 App；
- `AudioPlaybackCapture` 需要 Android 10+ 与 MediaProjection 授权；
- 无法保证捕获到本 App 自己的声音。

推荐方案：

1. **自定义 `AudioSink` 包装 ExoPlayer 的默认 AudioSink**，在写入扬声器前复制 48kHz/16bit/立体声 PCM 到环形缓冲；
2. 或实现 `AudioProcessor` 把 PCM 分流到 MiPlay 输入队列；
3. MiPlay 编码器从环形缓冲读取 1024 样本帧，编码 AAC 并发送。

这样：

- 支持现有 ExoPlayer 的所有流（MP3/AAC/HLS）；
- 不需要 MediaProjection/Root；
- API 24+ 可用（MediaCodec AAC 从 API 16 起可用）；
- 本地扬声器可同时出声，也可静音只投音箱。

### 3.3 代码复用清单

可直接移植（带作者授权与版权声明）：

| 原文件 | 用途 | 改动 |
|--------|------|------|
| `MiPlayMdnsDiscovery.kt` | MiPlay 设备发现 | 输出改为 `CastDevice` |
| `MiPlayControl.kt` | 8899 控制/鉴权/音量 | 包名与日志适配 |
| `MiPlayRtsp.kt` | 反向 RTSP/WFD 协商 | 包名适配 |
| `MiPlayAacEncoder.kt` / `AndroidMiPlayAacCodec.kt` | AAC-LC 编码 | 输入改为 App PCM 环形缓冲 |
| `MiPlayMediaPacketizer.kt` | ADTS/TS/RTP 封装 | 直接复用 |
| `MiPlayAudioPipeline.kt` | 节奏/时间戳 | 直接复用 |
| `MiPlayCastSession.kt` | 会话/多音箱/音量/延迟 | 去掉 MediaProjection/Root 捕获，改为注入 PCM 源 |
| `PcmFrameBuffer.kt` | PCM 环形缓冲 | 直接复用 |

不需要移植：

- `AudioPlaybackCapture`、`RootPlaybackAudioCapture`、SystemUI/Xposed 模块；
- Compose UI、DLNA 模式、MediaProjection 授权流程。

### 3.4 音频链路

```text
电台 URL → ExoPlayer 解码 → PCM(48k/16bit/stereo)
    ├─→ 本地 AudioSink（可选静音）
    └─→ PcmFrameBuffer → MiPlayAacEncoder → ADTS/MPEG-TS/RTP
        → MiPlayCastSession → 音箱
```

### 3.5 控制与状态

- `play(station)`：建立 MiPlay 会话，开始发送；
- `stop()`：停止发送、关闭 TCP/RTSP、释放编码器；
- `setVolume()`：调用 `MiPlayControl` 的音量命令；
- `pause/resume`：暂停/恢复 AAC 发送或音箱端控制；
- 状态：`连接中/已连接/发送中/失败原因`；
- 失败回退：DLNA（若设备支持）→ 系统妙播 → 蓝牙。

## 4. 兼容性与风险

1. **设备/固件**：原项目只在 LX06 固件 1.94.13 上实听验证；其他型号（Sound 2 Pro、OH2 等）需要逐台测试。
2. **协议稳定性**：MiPlay 私有协议可能随固件/系统升级变化；需要保留日志与回退路径。
3. **音质**：MiPlay 发送端使用 AAC-LC 256kbps 左右；电台源本身多为有损，实际听感可接受，但不是无损。
4. **延迟**：原项目默认 1 秒发送端偏移，可 0–2000ms 调整；音箱固件还会增加缓冲。
5. **CPU/电量**：持续 AAC 编码与发送，前台服务期间耗电高于 DLNA；需要 WakeLock/前台服务。
6. **合规**：作者授权解决代码版权；小米协议/商标/服务条款仍需评估，尤其是商用分发。
7. **维护**：需要自带协议回归测试；原项目的单元测试与抓包向量可作为基线。

## 5. 实施阶段

### 阶段 1：PoC（单音箱、当前电台）

- 移植发现 + 控制 + AAC + 包化 + RTSP 最小链路；
- 用固定 PCM 测试音验证连接与出声；
- 用真实电台 URL 验证 ExoPlayer PCM 分流；
- 目标设备：用户手上的具体型号。

### 阶段 2：产品化

- 统一投放 UI 增加 MiPlay 设备与状态；
- 播放/停止/音量/延迟；
- 失败回退与日志；
- 多音箱（可选）；
- 单元测试：包化字节向量、时间戳、状态机。

### 阶段 3：兼容性扩展

- 按型号/固件建立测试矩阵；
- 现代 SafetyAuth/S12 路径（openMiPlay 中有状态机，但当前主路径是 legacy-clear）；
- 与官方 SDK 路线并存：有权限时优先系统妙播，无权限时走本地 MiPlay。

## 6. 与官方 SDK 的选择建议

| 目标 | 建议 |
|------|------|
| 最快上线、只支持小米手机/系统妙播 | 官方 SDK（需权限） |
| App 内直接选设备、任意 Android、可控音量/延迟 | 开源 MiPlay 发送端 |
| 兼容旧 DLNA 音箱 | 保留现有 DLNA |
| 无 NAS、无服务器 | 开源 MiPlay 发送端 |
| 不想维护私有协议 | 官方 SDK |

**推荐组合**：

1. 保留现有 DLNA；
2. 用开源 MiPlayForWindows Android 核心实现 `MIPLAY` 直投（作者已授权）；
3. 系统妙播作为 HyperOS 上的零配置入口；
4. 蓝牙作为最终兜底；
5. 若后续拿到官方 SDK 权限，可把系统妙播作为首选，开源 MiPlay 作为无权限机型的补充。

## 7. 待确认

- 目标音箱型号/固件（决定 PoC 设备）；
- 是否需要多音箱同步；
- 是否允许前台服务持续 AAC 编码带来的耗电；
- 作者授权的书面范围（修改、闭源分发、商用）。
