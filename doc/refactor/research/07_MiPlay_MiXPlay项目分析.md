# 07 第三方项目分析：lieren2012/MiPlay 与 juneix/MiXPlay

> 版本号：0.1.0  
> 日期：2026-12-11  
> 分析对象：
> - `third_party/MiPlay`（https://github.com/lieren2012/MiPlay，commit `f30a1170ad5ec47bc347e15104b608b7720a553a`）
> - `third_party/MiXPlay`（https://github.com/juneix/MiXPlay，commit `1f7353457879eecf3514753c93322283f24998bc`）

## 1. 结论

| 项目 | 是否小米妙播 | 能否作为 Android 依赖直接调用 | 可利用方式 |
|------|--------------|-------------------------------|------------|
| `lieren2012/MiPlay` | **否**，是 CarPlay/CarLife 车机桥接项目 | **不能**。Rust workspace + 旧式 Android 原型，无 Gradle 库模块；协议面向 CarPlay/iAP2/MFi 车机，不是小米音箱 | 仅可作为 AirPlay 会话/加密代码的参考，不建议引入 |
| `juneix/MiXPlay` | **是**，局域网音频中枢，支持小米妙播/ AirPlay / DLNA | **不能嵌入**。仓库只有 README/安装脚本/图片，源码在 PyPI 二进制 wheel 中，且为专有软件（禁止再分发/修改/逆向） | 可作为**外部 HTTP 网关**：App 调用其 `/api/control`，由 MiXPlay 通过小米云服务让音箱拉流 |

因此：**这两个项目都不能作为“直接调用的 Android MiPlay 发送端库”**。  
真正可落地的路径是：

1. 系统级小米妙播（本 App 已适配 MediaSession，零 SDK）；
2. 可选接入 MiXPlay 作为局域网网关（HTTP API，需要单独部署 NAS/PC 服务）；
3. 申请小米澎湃OS开发者平台的 `miplay-open-sdk` 权限，在 App 内直接弹妙播选择器；
4. 蓝牙 A2DP 兜底。

## 2. lieren2012/MiPlay 代码分析

### 2.1 项目定位

README 明确说明：MiPlay 是“CarPlay/CarLife 互操作项目”，目标是：

```text
原车 CarPlay USB 口 -> Linux 开发板模拟 iPhone/CarPlay 发送端
-> 开发板提供 ICCOA Carlink 车机端 -> Android 手机厂商 Carlink 发送端
```

它与小米“妙播”只是重名，仓库内没有 Xiaomi MiPlay/MiPlay 投送实现。

### 2.2 目录与技术栈

- `crates/bridge-*`：Rust workspace，状态机、仿真传输、协议错误测试；
- `android/iccoa-sink`：旧式 Android 原型（`AndroidManifest.xml` + `java/`，无 Gradle 模块）；
- `android/MiPlay-0.4.x.apk`：对第三方 CarWith/CarLife APK 重新打包的产物；
- `docs/`：CarPlay/iAP2/AirPlay 会话、加密、硬件判定等文档。

AirPlay 相关代码：

- `AirplayBootstrap`：mDNS 发现 `_airplay._tcp` 车机；
- `AirplayClient`：RTSP 发送端，建立 AirPlay 会话、创建音频/视频流；
- `AirplayAuth` / `AirplayCrypto`：MFi `/auth-setup`、X25519、HKDF-SHA512、AES/ChaCha 流加密；
- `AirplayMessages`：bplist 消息与 PCM 音频格式协商。

这些代码是**面向 CarPlay 车机**的 AirPlay 发送端原型，依赖 iAP2/MFi、USB/NCM、CarWith 服务，不能直接当作通用 AirPlay 2 音箱发送端使用。

### 2.3 许可证与可用性

- 代码许可证：MIT（`LICENSE`）。
- `THIRD_PARTY.md` 明确：当前 Android APK 的运行时来自第三方 `base.apk`，仓库不声称拥有其开源许可；APK 与解码产物未提交。
- Android 模块不是 Android Gradle Library，没有 AAR、没有 Maven 坐标，无法在现有 Kotlin 工程中 `implementation`。
- 若强行移植，需要剥离 CarPlay/iAP2/MFi 依赖并重写设备发现、配对、音频会话，工作量与风险都高于直接实现 AirPlay 发送端。

**结论：不能直接调用；不建议作为依赖引入。**

## 3. juneix/MiXPlay 代码分析

### 3.1 仓库内容

GitHub 仓库只包含：

- `README.md`、`speaker.md`（支持的小米音箱列表）；
- `scripts/install.sh`（安装 `mixplay-hub`）；
- `img/` 截图与示意图；
- `LICENSE`、`THIRD-PARTY-NOTICES.md`。

**没有应用源码**。实际程序通过 PyPI `mixplay-hub`（分析版本 1.5.0）或 Docker 镜像分发，wheel 为 `cp312` 原生二进制。

### 3.2 运行架构（从 wheel 反解）

wheel 内包含 Python 源码与原生扩展，关键模块：

- `miplay_bridge.py`：启动 Rust `miplay-bridge` sidecar，作为**MiPlay 接收端**（手机 → MiXPlay），通过 `--pcm-port` 接收 PCM；
- `xiaomi.py`：小米账号登录、设备同步、`TargetController.play_url()`，调用 `mina_service.play_by_url()` / `play_by_music_url()`；
- `airplay_bridge.py` / `dlna_bridge.py`：接收 AirPlay/DLNA 输入；
- `airplay_egress.py` / `dlna_egress.py`：向 AirPlay/DLNA 音箱输出；
- `web/api.py`：aiohttp Web 控制台与 HTTP API，默认端口 `8820`。

即 MiXPlay 是“**服务端音频中枢**”：手机先投到 MiXPlay，MiXPlay 再通过小米云服务或 DLNA/AirPlay 输出到音箱。它不是 Android 发送端库。

### 3.3 可调用的 HTTP API（已验证）

从 `web/api.py` 提取的路由：

- `GET /api/targets`：运行时输出目标列表；
- `GET /api/devices`：小米设备列表；
- `GET /api/status`：状态；
- `POST /api/control` 与 `POST /api/v1/control/play`：通用播放控制；
- `POST /api/v1/session/control`：会话控制。

`POST /api/control` 请求体：

```json
{
  "action": "play_url",
  "target": "<target id 或 did>",
  "url": "https://电台流地址",
  "volume": 50,
  "metadata": {"title": "电台名"}
}
```

处理逻辑（`handle_control_play`）：

- `action=play_url`：调用 `app_instance.play_url_to_targets(target, url)`；
- `action=stop/pause`：停止/暂停目标；
- `action=set_volume`：设置音量；
- 返回 `{"ok": true/false}`。

`play_url_to_targets` 最终走 `TargetController.play_url()`，即小米云 `mina_service.play_by_url()`。因此**不需要 DLNA**，但需要：

1. 一台常开的 NAS/PC/盒子运行 MiXPlay；
2. MiXPlay 内登录小米账号并同步到音箱；
3. App 与 MiXPlay 在同一局域网；
4. 音箱支持小米云播放（新机型普遍支持）。

### 3.4 许可证与集成边界

`LICENSE` 写明：

- Copyright (c) 2024-2026 juneix. All rights reserved.
- MiXPlay 为专有软件，仅允许个人、非商业使用；
- 未经书面许可，禁止再分发、修改、逆向工程或商业转售专有模块。

因此：

- **不能**把 wheel/源码复制进本仓库或 APK；
- **不能**修改其代码；
- 可以作为外部服务，通过其公开 HTTP API 互操作；
- 需要在文档/UI 中明确“需要用户自行部署 MiXPlay”，不能捆绑分发。

### 3.5 安全性

- API 未看到鉴权头，默认监听 `0.0.0.0:8820`；
- 只应在可信局域网使用，不能暴露到公网；
- 小米账号凭证保存在 MiXPlay 服务端，本 App 不接触账号密码。

## 4. 与现有 App 的集成方案

### 方案 A：MiXPlay 网关（推荐作为新音箱的兼容路径）

App 增加“MiXPlay 网关”设置：

1. 用户填写 `http://<NAS/IP>:8820`；
2. App `GET /api/targets` 获取目标音箱；
3. 播放时 `POST /api/control`：

```json
{"action":"play_url","target":"<did>","url":"<电台流>","volume":50}
```

4. 停止/暂停/音量复用同一接口；
5. 播放状态可从 `GET /api/status` 或 `/api/v1/pipeline` 轮询。

优点：不依赖 DLNA；支持新小米音箱；App 改动小。  
限制：必须部署 MiXPlay；依赖小米云；有额外延迟；许可证禁止捆绑。

### 方案 B：官方 miplay-open-sdk

在小米澎湃OS开发者平台注册应用、开通“妙播”能力，拿到 Maven 仓库后接入：

```kotlin
MiplayAudioManager(context, "xiaomiradio")
    .also { it.openRoutePicker() }
```

优点：App 内直接弹设备列表，体验最好。  
限制：需要开发者资质/审核；`openRoutePicker()` 无权限返回 `-2`；当前反射兜底无法绕过权限。

### 方案 C：系统级小米妙播

App 已适配 MediaSession，用户从控制中心/通知栏媒体输出选择音箱即可。  
优点：零开发、零权限；缺点：入口不在 App 内。

### 方案 D：蓝牙 A2DP

所有新音箱可用；App 本地播放，系统路由到蓝牙。  
优点：兼容性最好；缺点：失去 WiFi 多房间/无损。

## 5. 建议

1. **不要**把 `lieren2012/MiPlay` 引入构建；它与小米妙播无关。
2. **不要**把 MiXPlay 代码/二进制打包进 APK；许可证不允许。
3. 短期：把播放页“小米妙播”入口做成显眼按钮，失败时明确引导控制中心/蓝牙。
4. 中期：增加可选“MiXPlay 网关”设置，通过 HTTP API 让新音箱播放，作为 DLNA 的替代通路。
5. 长期：申请官方 `miplay-open-sdk` 权限，做 App 内妙播选择器。

## 6. 验证记录

- 两个仓库已作为 git submodule 加入 `third_party/`，未参与 Gradle 构建。
- MiXPlay 1.5.0 wheel 已下载并解包到临时目录分析，未提交任何 wheel/二进制。
- API 路由与请求体来自 `mixplay/web/api.py` 的 `handle_control_play`。
- 未在真机/真实小米账号环境验证 MiXPlay 播放链路。
