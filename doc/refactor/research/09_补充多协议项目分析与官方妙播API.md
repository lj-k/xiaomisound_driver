# 09 补充多协议项目分析（MiPlayForWindows / CastFabric / miplay-bridge）

> 版本号：0.1.0  
> 日期：2026-12-11  
> 关联文档：[08_多协议投放项目分析与统一投放模块设计.md](08_多协议投放项目分析与统一投放模块设计.md)

## 1. 本轮补充的 submodule

| 路径 | 仓库 | commit | 许可证 | 角色 |
|------|------|--------|--------|------|
| `third_party/miplayforwindows` | https://github.com/SUlTlUS/MiPlayForWindows | `9182c5f` | **未声明** | Windows + Android MiPlay **发送端** |
| `third_party/fusionplay-android` | https://github.com/rosienosiesie/FusionPlay-Android | `b43fe11` | AGPL-3.0 | 多协议**接收端** |
| `third_party/para-miplay-bridge` | https://github.com/Para-Ecoli/miplay-bridge | `3a13eca` | CC BY-NC-SA 4.0 | MiPlay/DLNA **接收端**（Go） |
| `third_party/castfabric` | https://github.com/DjangoAILab/CastFabric | `5b7733e` | MIT | 多协议**服务端网关** |

补充说明：

- 用户给出的 `https://github.com/wangerzi/CastFabric` 已不可访问（GitHub 返回 Repository not found）；搜索到的同名为 `DjangoAILab/CastFabric`，MIT，已按该仓库收纳。
- `loyoi/myplay`、`MiXPlay` 上一轮已收纳；`fusionplay-miplay-sdk/src` 属于 `loyoi-myplay` 子目录，无需重复 submodule。

## 2. MiPlayForWindows：本轮最重要的发现

### 2.1 它是什么

`SUlTlUS/MiPlayForWindows`（仓库对外名称 DLNACast）是一个 Windows 工具，把系统声音投到 DLNA 或小米音箱 MiPlay。仓库内同时包含：

- `src/DLNACast.Core/MiPlay/`：完整的 MiPlay 发送端协议实现（C#）：
  - mDNS `_mi-connect._udp` / `_lyra-mdns._udp` 发现；
  - TCP 8899 控制、挑战应答、Safety 加密；
  - 反向 RTSP/WFD 协商、RTP/MPEG-TS/ADTS 封装；
  - AAC 编码、媒体时钟、首包突发与稳态节奏；
- `android/app/src/main/java/com/suitius/dlnacast/miplay/`：**Android Kotlin 移植**：
  - `MiPlayCastSession`、`MiPlayControl`、`MiPlayRtsp`；
  - `MiPlayAacEncoder`、`MiPlayMediaPacketizer`、`MiPlayAudioPipeline`；
  - `MiPlayMdnsDiscovery`、`CastProtocol`、`CastSession`；
  - 支持 AudioPlaybackCapture 捕获系统音频、MediaCodec AAC-LC、多音箱组会话、时间偏移、通知栏控制。

README 声称在小米音箱 LX06（固件 1.94.13）上实际听到声音；其他型号仍需验证。

### 2.2 能否直接调用

**不能。** 仓库没有 LICENSE 文件，`openMiPlay` 也明确写“No license has been selected yet”。无许可证意味着默认版权保留，不能复制、修改或分发其代码。即使它是 Kotlin、结构和本 App 很接近，也不能直接拿来编译进 APK。

### 2.3 如果拿到授权，价值最大

它是最接近“手机 App 内直接投新小米音箱”的实现：

- 不需要 DLNA；
- 不需要小米开发者平台的妙播权限；
- 通过 MiPlay 私有协议直接向音箱推 AAC；
- 已有 Android 音频采集、编码、封包、RTSP、多音箱代码。

接入思路（需作者授权或 clean-room 重写）：

1. 用 ExoPlayer 播放电台，接入 `AudioProcessor`/自定义 `AudioSink` 取得 48kHz 立体声 PCM；
2. 用 MediaCodec 编码 AAC-LC；
3. 按 MiPlayForWindows 的 8899/RTSP/WFD 流程建立会话；
4. 封装 ADTS/MPEG-TS/RTP 并发送；
5. 复用本 App 的前台服务、通知、定时与音量控制。

难度主要在协议鉴权与设备/固件兼容性，代码结构本身已由该项目验证过。

## 3. CastFabric：最适合作为“统一投放网关”

### 3.1 它是什么

`DjangoAILab/CastFabric` 是 MIT 许可的 Python 服务端音频中枢：

- 接收端：DLNA、AirPlay、小米妙播；
- 输出端：标准 DLNA MediaRenderer；小米云输出作为显式启用的兼容扩展；
- 每台音响独立 Receiver Suite，支持多音响并行；
- 内嵌 Web 控制台与 MCP，提供完整 HTTP API；
- 妙播接收为 AAC → 48kHz PCM → HTTP WAV/L16 → DLNA DMR。

### 3.2 可直接调用的 API

```http
GET  /api/v1/targets
POST /api/v1/playback/url
     {"target_id": "<target>", "url": "https://电台流"}
GET  /api/v1/playback/{target_id}
POST /api/v1/playback/{target_id}/pause
POST /api/v1/playback/{target_id}/stop
POST /api/v1/playback/{target_id}/volume
```

`miair/outputs/xiaomi.py` 使用小米云 `play_by_url/player_pause/player_stop/player_set_volume`；`miair/outputs/dlna.py` 使用标准 DLNA。

### 3.3 能否直接调用

- **作为 Android 库：不能**，它是 Python 服务端；
- **作为外部网关：可以**，MIT 许可，API 清晰；
- **移植小米云输出到 Kotlin：可以**，MIT，保留版权声明即可；但仍需小米账号登录与设备同步。

相比 MiXPlay：

- CastFabric 开源、MIT、可审计、可修改；
- API 更完整（目标管理、播放、暂停、停止、音量、播放列表、MCP）；
- 输出优先 DLNA，不绑定小米账号；小米云只是可选扩展；
- 妙播接收端是“手机 → 服务端”，不是“服务端 → 音箱”的妙播发送端；输出仍走 DLNA 或小米云。

## 4. 其他项目结论

### 4.1 FusionPlay-Android

- AGPL-3.0，Flutter + Kotlin + Rust 多协议**接收端**；
- `FusionPlay.MiPlaySdk` 是 MiPlay 接收 SDK（`MiPlayReceiver::start`、`ReceiverController`），不是发送端；
- Android 构建需要 Rust NDK、Flutter；不适合直接并入本 App。

### 4.2 Para-Ecoli/miplay-bridge

- Go 编写的 MiPlay + DLNA **接收器**，部署在 NAS/小主机，声卡直出；
- 许可证 CC BY-NC-SA 4.0：非商业、相同方式共享；
- 不是发送端，不能帮手机把音频投到小米音箱。

### 4.3 loyoi/myplay 的 `fusionplay-miplay-sdk/src`

- Rust 接收端源码，包含 mDNS 发现、TCP 8899、SafetyAuth、RTSP/RTP、AAC 解码；
- 对理解协议有价值，但方向相反；
- AGPL-3.0，不能直接并入闭源 APK。

## 5. 官方小米妙播 API 到底能不能直接调用

官方文档：<https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1944>

文档确实给出了 API：

```java
MiplayAudioManager manager = new MiplayAudioManager(context, "ref");
manager.openRoutePicker();
```

但要满足三个条件：

1. **手机系统提供 `MiplayAudioManager`**（HyperOS 系统类）；
2. **应用已集成 `com.mi.milink:miplay-open-sdk:1.0.0`**；
3. **应用已在小米澎湃OS开发者平台注册并开通“妙播”能力**，拿到对应的 Maven 仓库地址/权限。

公开文档里的仓库地址是 `xxxxx/仓库地址`，Maven Central 与阿里云公共仓库都没有该 artifact（已验证 404）。未开通权限时，`openRoutePicker()` 返回 `-2`（调用方无权限）。

另外，妙播 SDK 的模型是“把当前 MediaSession 的媒体音频投送到系统妙播设备”，不是“给一个设备 ID + URL 就能让它拉流”。所以：

- **系统控制中心妙播**：不需要 SDK，适配 MediaSession 即可，但入口在系统 UI；
- **App 内弹妙播设备列表**：需要 SDK + 开发者权限；
- **App 内指定设备并传 URL**：官方 SDK 不提供这种 API；要么走小米云 `play_by_url`，要么走 MiPlay 私有协议推流。

这也解释了为什么当前反射调用只能打开选择器，且在没有权限时返回 -2。

## 6. 结论与建议

| 方案 | 许可证 | 能否直接用于本 App | 推荐度 |
|------|--------|--------------------|--------|
| MiPlayForWindows Android 代码 | 未声明 | 不能（需授权） | 拿到授权后最高 |
| CastFabric 服务端 | MIT | 可作为外部网关；可移植小米云输出 | 高（需部署服务） |
| 官方 miplay-open-sdk | 官方 | 需开发者权限 | 最高（体验最好） |
| 系统小米妙播 | 系统 | 已可用（控制中心） | 立即可用 |
| MiXPlay | 专有 | 仅 HTTP API | 中 |
| miplay-bridge / FusionPlay | CC BY-NC-SA / AGPL | 接收端，方向相反 | 低 |

建议顺序：

1. 先接入 **CastFabric HTTP 网关**（MIT、API 完整、可审计），App 增加服务器地址与目标选择；
2. 同时申请官方 `miplay-open-sdk` 权限；
3. 若希望完全本地、无服务器，联系 `SUlTlUS/MiPlayForWindows` 作者获取 Android 代码授权，再移植其 MiPlay 发送端；
4. 不建议在无许可证情况下复制 MiPlayForWindows/openMiPlay 代码。
