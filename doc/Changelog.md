# Changelog

> 版本号：0.4.11

## 0.4.11 (2026-12-31)

### 需求
「在定时设置中增加一个备用播放输出。如果选择的播放输出无法链接，使用备用输出。」

### 变更
- 定时编辑页新增“备用输出”（可多选设备与声道），支持“不使用备用”；留空即不启用。
- 主输出一台都没连上时自动改用备用输出，一次会话只切换一次，避免主→备→主来回切换。
- 主输出部分成功时保持现状，不打断已在出声的设备；切换前有会话守卫，停止/切台后不再拉起。
- 回退链：矩阵模式 主→备用→ERROR（仍不回退手机扬声器）；单设备模式 主→备用→手机扬声器。
- 切换时复用已录好的预缓冲延迟流，不重连上游；同时修正单设备回退本机时丢弃预缓冲的问题。
- 数据库 v5→v6 仅新增列 `backupOutputsSpec`，旧任务无损升级；任务卡片显示“｜备用 X”。
- 新增 `ScheduleBackupPolicy`（纯逻辑）：切换判定、备用筛选（剔除已试/已删除设备）、保存前校验。

### 构建
- versionCode=411 / versionName=0.4.11

### 验证
- 全量 JVM 单测 209 项通过（0 失败 / 0 跳过）；新增 `ScheduleBackupPolicyTest` 14 项、`ScheduleTaskBackupTest` 3 项、`DatabaseMigrationTest.migration_5_to_6_addsBackupOutputsSpec`、`OutputTargetTest.decode_ignoresMalformedBackupSpec`。
- `:app:assembleDebug` 与 `:app:assembleRelease` 通过；`app-release.apk` 3,909,789 字节，SHA-256 `fa8957a7f8003988a6cc07fe5a0c92aadc1e653f473af806dfe9467a6392f0fc`。
- `aapt2 dump badging`：`versionCode='411' versionName='0.4.11'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.10 同钥）。
- 真机验证项：定时任务配置“手机扬声器”为主、“音箱”为备用（或反向），把主输出设备关机/断网，到点应听到备用输出出声，日志出现 `[播放] 主输出全部失败（…），切换到备用输出 …`；旧任务升级后应保留原输出与时间设置。

### 发布
- Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.11

## 0.4.10 (2026-12-30)

### 需求
「你看看之前我的要求，我已经指定了预缓冲时长作为缓冲队列的长度了」
（对应原始需求 V0.0.7 / U3：设置 N 分钟预缓冲，提前 N 分钟录制，网络抖动小于 N 分钟不中断）

### 变更
- 新增 `PlaybackBufferPolicy` 作为缓冲长度唯一口径：缓冲队列长度 = 用户设置的“预缓冲时长 N 分钟”（0~60）。
- ExoPlayer 缓冲由硬编码 15~60 秒改为按 N：上限 N 分钟，下限保底 15 秒；起播仍只等 2 秒、重缓冲 3 秒。
- 妙播 PCM 推流队列由固定 60 秒改为按 N 分钟，保底 30 秒；超过 10 分钟（约 115MB）按内存上限收敛。
- 预缓冲开始与每次起播都记录“缓冲口径=预缓冲N分钟 队列Xs ExoPlayer缓冲…”，妙播统计补充队列容量。
- 手动播放仍然立刻出声：不额外等待，队列从空开始增长，只有音箱侧收流变慢时才出现延迟。

### 构建
- versionCode=410 / versionName=0.4.10

### 验证
- 全量 JVM 单测 190 项通过（0 失败 / 0 跳过），新增 `PlaybackBufferPolicyTest` 6 项（分钟归一化、队列保底/上限、容量换算、缓冲上限保底、最小不超过最大、起播缓冲不随 N 变化）。
- `:app:assembleDebug` 与 `:app:assembleRelease` 均通过；`app-release.apk` 3,904,781 字节，SHA-256 `708a0ead3ddb94c99fce335858beb8ea597086312d6058f967b4e7ce43902561`。
- `aapt2 dump badging`：`versionCode='410' versionName='0.4.10'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.9 同钥）。
- 真机验证项：定时任务按预缓冲 N 分钟播放时，起播日志应出现 `缓冲口径=预缓冲=N分钟 队列=…s ExoPlayer缓冲=…ms`；妙播统计里的“容量”应等于 N 分钟（超过 10 分钟按 600 秒收敛）。手动播放应仍是点下即出声。

### 发布
- Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.10

## 0.4.9 (2026-12-30)

### 需求
「音频缓冲不应该在手机端吗」「我不需要追上直播点，延迟没关系，关键是不卡顿断流」

### 变更
- 策略调整：由“丢最旧帧保持实时”改为“延迟优先”——短时网络/音箱抖动一律用延迟吸收，不丢音、不中断。
- ExoPlayer 显式加载缓冲：`setBufferDurationsMs(15000, 60000, 2000, 3000)`（最少 15 秒、最多 60 秒、起播 2 秒、重缓冲 3 秒）。
- 妙播 PCM 队列由约 1.5 秒扩到 **60 秒**，只有真的塞满才丢最旧；统计日志新增“排队延迟≈Ns”，延迟 ≥20 秒记 W 级提示但按策略不丢音。
- 预缓冲延迟流耗尽后的等待由 20 秒缩短到 **3 秒**，尽快结束延迟流并切实时流，减少无声等待。
- 停止播放、切流时继续输出妙播队列/丢帧/阻塞统计，便于判断是音箱侧持续偏慢还是手机侧问题。

### 构建
- versionCode=409 / versionName=0.4.9

### 验证
- 全量 JVM 单测 184 项通过（0 失败 / 0 跳过）。
- `:app:assembleDebug` 与 `:app:assembleRelease` 均通过；`app-release.apk` 3,904,461 字节，SHA-256 `b110d1fdbc553fd23c77ac1f54524a10e06afb021263b7b396bd7a5ed7cec321`。
- `aapt2 dump badging`：`versionCode='409' versionName='0.4.9'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.8 同钥）。
- 真机验证项：锁屏长时间播放应不再出现整段无声；日志正常时为 `[输出] 妙播 PCM 统计：排队=…B(≈Ns…)`，队列积压仍持续出声，只有超过 60 秒才丢最旧。

### 发布
- Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.9

## 0.4.8 (2026-12-30)

### 问题
播放约 1 分钟后无声，直到点亮/解锁屏幕才恢复。0.4.7 日志显示进程没有被冻结（预缓冲心跳 15 秒一条无缺口、发送统计持续 6KB/s），但播放位置 60 秒墙钟只前进 18.5 秒，状态仍是 PLAYING——典型的“音频线程被背压顶住”。

### 根因
- 输出为单设备妙播，本机静音分流；PCM 由 `MiPlayPcmSink` 在 ExoPlayer 音频线程直接写入 `MiPlayPcmBus`。
- 上游 `MiPlayCastSession` 的 PCM 缓冲只有 4 帧（约 100ms）且 `preserveFrameSequence=true`，`enqueue` 以 50ms 为步长阻塞等待空闲槽位。
- 音箱侧收流一慢（锁屏后 Wi-Fi 省电、音箱 TCP 缓冲吃满），背压立刻传到 ExoPlayer：位置停走、无报错、本地又静音 → 用户听到“停住”；屏幕点亮后 Wi-Fi 恢复，声音才接上。

### 变更
- `MiPlayPcmSink` 改为“有界队列（约 1.5 秒）+ 后台搬运线程”：ExoPlayer 线程只入队，队列满丢最旧，绝不阻塞；统计已推字节、丢帧块数/字节、阻塞次数/累计与最长时间，每 30 秒与停止时落盘。
- 新增 `PcmRealtimeQueue`（纯逻辑，5 项单测）：满时丢最旧、超大块直接丢弃、峰值水位统计。
- 远端输出（妙播/DLNA）播放期间补持 CPU 与 Wi-Fi 高性能锁，停止播放时释放，避免锁屏后 Wi-Fi 省电导致断流。
- 新增“进度落后/恢复”日志：看门狗每 5 秒采样播放位置，15 秒窗口内前进不足墙钟 80% 记 W 日志（含妙播 Sink 队列/丢帧/阻塞统计），恢复时记录停滞时长。

### 构建
- versionCode=408 / versionName=0.4.8

### 验证
- 全量 JVM 单测 184 项通过（0 失败 / 0 跳过），新增 `PcmRealtimeQueueTest` 5 项。
- `:app:assembleRelease` 通过；`app-release.apk` 3,903,985 字节，SHA-256 `f7d2cb5baea242123954bee74c587beec374abc9802bc14682e95ae072932f25`。
- `aapt2 dump badging`：`versionCode='408' versionName='0.4.8'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.7 同钥）。
- 真机验证项：锁屏播放妙播满 1 分钟后应继续出声；若音箱侧仍变慢，日志会出现 `[输出] 妙播 PCM 统计`（丢帧/阻塞）与 `[播放] 进度落后/恢复`，而不再是整段无声。

## 0.4.7 (2026-12-29)

### 需求
「日志还是不够详细，需要增加更多的条目，不然找不到，不太好定位问题。」

### 变更
- 新增 `DeviceDiagnostics`：记录电量优化豁免、精确闹钟、屏幕、网络类型、电量/充电状态；应用启动、定时预缓冲与到点触发、播放请求与停止时各落盘一次。
- 调度侧：预缓冲触发与到点触发日志增加“计划开始时间 / 实际触发时间”、预缓冲分钟、重复模式与当前状态，便于判断是否被系统延迟。
- 预缓冲侧：启动记录上游地址、名义码率、目标秒数、容量与窗口；每次上游连接记录序号、状态码、Content-Type、首字节耗时、首块大小；录制统计补“已录/目标”；码率更新日志统一前缀。
- 预缓冲侧：环形缓冲写满覆盖未读数据时记录本次与累计丢失字节（60 秒节流，避免刷屏）；停止时记录原因与单行统计摘要（已录/码率/目标/可用/上游尝试/重连/挂起/客户端/覆盖丢失）。
- 预缓冲侧：客户端接入编号、延迟与类型；发送统计、落后跳读、耗尽等待/结束、断开发送量/原因/服务时长全部补齐。
- 播放侧：起播摘要含矩阵开关、音量、渐进、预缓冲判定（已录/目标/要求）与环境快照；延迟流结束/出错切流记录本段时长与预缓冲统计；停止播放记录会话时长、输出、统计与环境。
- 输出侧：DLNA 每个设备记录连接开始（控制地址）、就绪耗时、失败原因、播放指令失败原因与音量下发。
- 关键日志统一加 `[调度]` `[预缓冲]` `[播放]` `[输出]` `[诊断]` 前缀，导出后可直接按前缀检索。

### 构建
- versionCode=407 / versionName=0.4.7

### 验证
- 全量 JVM 单测 179 项通过（0 失败 / 0 跳过）。
- `:app:assembleRelease` 通过；`app-release.apk` 3,901,341 字节，SHA-256 `4f31ff33420c711925bca095bf19741b49198bffd69b1cda2dfd79e43b3e2e47`。
- `aapt2 dump badging`：`versionCode='407' versionName='0.4.7'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.6 同钥）。
- 真机验证项：导出日志中可直接按 `[诊断]` `[调度]` `[预缓冲]` `[播放]` `[输出]` 检索；预缓冲每 15 秒心跳、每 60 秒录制统计，停止时有一条完整统计摘要。

## 0.4.6 (2026-12-29)

### 问题
0.4.5 发布后的链路模拟测试（[TimeshiftPipelineSimulationTest](app/src/test/java/com/radio/xiaomiapp/player/TimeshiftPipelineSimulationTest.kt)）暴露两处遗留缺陷：

- 开播只看“已录 ≥ 60 秒”。冻结后若上游在 07:38:07~07:40:00 恢复，到点已录 171 秒仍会启用延迟流，按 6000 B/s 只够播 171 秒，07:42:51 再次耗尽切流。
- 录制侧每 3 秒无条件把码率覆盖为实测值。上游实测 60 秒吐出 81 秒音频（服务器突发），3 秒窗口实测可达 9168 B/s（真实 6000 B/s），发送节流被抬高后快放 1.5 倍，延迟被系统性吃掉。

### 变更
- `TimeshiftAdequacy.requiredSeconds(targetSeconds, minSeconds=60)`：阈值改为“预缓冲目标 50%”，10 分钟任务要求 300 秒、2 分钟任务仍为 60 秒。
- `BitrateSmoother`：码率按窗口实测值限幅逼近，单次最多 ±20%，忽略 ≤4000 B/s 的读数。
- `TimeshiftRelay`：码率实测窗口 3 秒 → 15 秒并接入 `BitrateSmoother`，每次更新记录“预缓冲码率更新 X → Y（窗口 ms 实测 Z）”；新增 `targetSeconds()`。
- `PlaybackService`：开播判定改用半目标阈值，日志补“目标 N 秒，要求至少 M 秒”。

### 构建
- versionCode=406 / versionName=0.4.6

### 验证
- 全量 JVM 单测 179 项通过（0 失败 / 0 跳过）：新增 `requiredSeconds` 2 项、`BitrateSmoother` 2 项，模拟测试改为断言半目标阈值。
- `:app:assembleRelease` 通过；`app-release.apk` 3,896,785 字节，SHA-256 `4055cdd3b034b95ca5e109d031e652383e7670c057f093bbd2998502f2b84140`。
- `aapt2 dump badging`：`versionCode='406' versionName='0.4.6'`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`（与 0.4.5 同钥）。

## 0.4.5 (2026-12-29)

### 问题
0.4.3 定时任务到点没有声音。日志显示 07:30 启动 10 分钟预缓冲，到 07:38 只写入 151,249 字节（约 25 秒音频），期间没有任何“预缓冲录制统计”，30 秒读超时也拖到 07:38:01 才触发——锁屏期间应用被系统挂起/冻结。

### 变更
- 预缓冲期间除 CPU 唤醒锁外新增 Wi-Fi 高性能锁（`WIFI_MODE_FULL_HIGH_PERF`），停止预缓冲时一并释放，减少锁屏后 Wi-Fi 省电导致的拉流停滞。
- `TimeshiftRelay` 新增每 15 秒一次的“预缓冲心跳”日志（写入位置、本轮字节、实测 B/s、可用字节、码率、心跳间隔）；间隔比设定值多 10 秒以上时以 W 级日志标明“进程被系统挂起或调度严重延迟”。
- 到点开播前校验预缓冲已录音频时长，不足 60 秒改用实时流，避免延迟流几十秒内放空后卡在“缓冲中”。
- 定时页在精确闹钟已授权但未加入电池优化白名单时提示“系统可能冻结后台”，可一键跳转白名单授权，失败回退应用详情页。
- 新增 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 权限。

### 构建
- versionCode=405 / versionName=0.4.5

### 验证
- `:app:testDebugUnitTest :app:assembleDebug` 通过；全量 JVM 单测 170 项通过（0 失败 / 0 跳过），新增 `TimeshiftAdequacy` 2 项（25 秒/59 秒回退实时流，60 秒/600 秒使用延迟流）。
- `:app:assembleRelease` 通过；`app-release.apk` 3,896,553 字节，SHA-256 `eb867224c435dd9d3f60c9bb68b3915063d5d9b71a6f6c0148fdf013c335b610`。
- `aapt2 dump badging`：`versionCode='405' versionName='0.4.5'`，targetSdk 36。
- `apksigner verify`：证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.4.4 同钥，可直接覆盖安装。
- 待真机确认：锁屏过夜后日志应出现连续 15 秒“预缓冲心跳”；若仍出现“心跳间隔=…比设定多出…”则说明系统仍在冻结后台，需把省电策略改为“无限制”。
- 发布后补充链路模拟测试 `TimeshiftPipelineSimulationTest` 6 项（重放冻结时间线、慢速滴流、码率偏差、环形回绕），全量单测 176 项通过（0 失败 / 0 跳过）；模拟同时暴露“60 秒阈值偏松”和“3 秒实测码率被服务器突发抬高”两处遗留问题，待下个版本处理。

### 发布
- GitHub Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.5（资产 `app-release.apk`，3,896,553 字节）

## 0.4.4 (2026-12-28)

### 修复
- 修复点击“输出”标签闪退：0.4.3 新增的 M3 `MaterialSwitch` 在 MaterialComponents（M2）主题下测量阶段以空 CharSequence 构建 `StaticLayout` 抛 NPE（`StaticLayout.<init>` → `SwitchCompat.onMeasure` → `LinearLayout.measureVertical`）
- 输出页矩阵开关改用与定时页一致的 M2 `com.google.android.material.switchmaterial.SwitchMaterial`，并显式 `app:showText="false"`，不再构建开关内部文字布局
- 矩阵开关标签改为独立 `TextView`（`SwitchCompat` 不渲染 `android:text`），避免关闭开关内部文字后标签丢失

### 构建
- versionCode=404 / versionName=0.4.4

### 验证
- `:app:testDebugUnitTest :app:assembleDebug` 通过；全量 JVM 单测 168 项通过（0 失败 / 0 跳过），与 0.4.3 基线一致。
- `:app:assembleRelease` 通过；`app-release.apk` 3,895,321 字节，SHA-256 `ea61e8852079ce920fe3a93b8c8d3a747e5ae3a888a939634717290131df686b`。
- `apksigner verify` 通过，证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.4.3 同钥。
- 产物内 `classes.dex` 只引用 `com.google.android.material.switchmaterial.SwitchMaterial`，不含 `materialswitch.MaterialSwitch`。
- 待真机确认：点击底部“输出”标签进入输出页不再闪退。

### 发布
- GitHub Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.4（资产 `app-release.apk`，3,895,321 字节）

## 0.4.3 (2026-12-23)

### 需求
仍然没有声音；需要在设置里增加“关闭矩阵播放”的开关，关闭后改为单设备直出；同时补充日志，便于定位无声原因。

### 变更
- 新增 `PlaybackSettings`：输出页顶部“矩阵播放（多设备同时输出）”开关，默认开启，关闭状态持久化。
- 单设备直出：矩阵关闭时只使用选择列表第一个设备；妙播只尝试 1 次；远端设备失败自动回退手机扬声器；现场选择同步收敛为 1 个，避免页面显示 4 台却只播 1 台。
- 输出页在单设备模式下改为单选（选新设备即替换），关闭矩阵时若已选多台只保留第一台。
- 新增 `AudioDiagnostics` 诊断日志：系统媒体音量/最小值、系统是否在出声、音频模式、全部输出设备、ExoPlayer 实际路由、播放器音量、音频会话、解码轨道（音频/视频组数与支持数）、位置与缓冲百分比。
- `PlaybackService` 在“播放请求 / 播放器创建 / 首音就绪 / 轨道变化 / 音频会话建立 / isPlaying 变化 / 定期检查 / 音量变更”处落盘诊断信息。
- `TimeshiftRelay`：监听 socket 关闭时直接退出 accept 循环，同类异常 10 秒内只记一次，修掉单份日志 689 条“预缓冲监听异常”的刷屏。

### 验证
- `OutputSelectionRulesTest` 增至 8 项：新增矩阵开启全量生效、关闭只保留第一个、单设备保留本地扬声器。
- 全量 JVM 单测 168 项通过（0 失败 / 0 跳过）。
- `:app:assembleRelease` 通过；`app-release.apk` 3,911,455 字节，SHA-256 `a245a2f1546fad429f185fd993580669f915f93b692ee5a9b9db246d7102bea5`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.4.2 同钥。

### 发布
- GitHub Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.3（资产 `app-release.apk`）

## 0.4.2 (2026-12-22)

### 问题
播放页显示的输出设备与“输出”页选择不一致。0.4.1 虽然统一了播放链路的数据源，但两个页面仍各自渲染：播放页读会话输出，输出页按状态挑数据；且状态变化时输出页不重载选择，导致两页显示错位。

### 修复
- `OutputSelectionStore` 增加 `selection: StateFlow`，写入即通知；首次访问自动载入并迁移 0.4.0 配置。
- `OutputSelectionRules.displayOutputs(session, selection)` 改为“现场选择优先，空则回退会话”，播放页与输出页调用同一条规则。
- `PlayerViewModel` 暴露 `selection`，`applyOutputs` 用 `isActive` 判断是否需要重启播放（暂停态改输出不再误触发播放）。
- 播放页订阅 `selection`，设备名按“会话名称 → 已保存设备 → 设备#ID”顺序解析，改输出后立即重渲染。
- 输出页同时订阅 `selection` 与播放状态，任一变化即按同一规则重算并刷新列表。

### 验证
- `OutputSelectionRulesTest` 更新为 5 项：现场选择优先、任务覆盖旧会话、空值回退、播放/空闲结果一致、活跃状态判定。
- 全量 JVM 单测 165 项通过（0 失败 / 0 跳过）。
- `:app:assembleRelease` 通过；`app-release.apk` 3,890,753 字节，SHA-256 `fdb93d5feaec4b114b226db080f6b3ec048bf1463e677d5c9f8981c765715c64`；`apksigner verify` 证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.4.1 同钥，可直接覆盖升级。

### 发布
- GitHub Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.2（资产 `app-release.apk`）

## 0.4.1 (2026-12-21)

### 背景
用户反馈：在“输出”页改成蓝牙后，播放页仍显示定时任务设置的那 4 台设备；现场手动播放与定时播放各有一套输出，互相覆盖。日志 `xiaomiradio-log-20261221-075820.txt` 显示 `07:56:49.005 播放 … 输出=4:stereo, 1:stereo, 2:stereo, 3:stereo`，与定时任务输出完全一致，而用户在此期间刚改过输出。

### 重构：现场输出单一真源
- 新增 `player/OutputSelectionStore`：唯一保存“当前该用哪些设备”的存储，带 `MANUAL/SCHEDULE` 来源与 `revision`；自动迁移 0.4.0 的 `last_outputs`/`last_device_id`。
- 新增 `player/OutputSelectionRules`：播放中显示真实会话输出，`IDLE/ERROR/PAUSED` 显示现场选择；纯逻辑可单测。
- 删除 `PlaybackOutputPrefs`，所有读写改走 `OutputSelectionStore`。

### 修复
- `PlaybackService.startPlayback` 每次真正起播都把本次输出写回现场选择，并记录来源；定时触发通过 `ScheduleReceiver` 传入 `Origin.SCHEDULE`，满足“定时启动时用任务输出覆盖现场输出”。
- `PlayerFragment` 点播/出错重试/新建定时任务预填改为读取现场选择，不再复用上次会话的输出。
- `OutputFragment` 初始与 `onResume` 都从现场选择同步（播放中除外），修掉“改成蓝牙后仍显示 4 台”的显示残留。
- `MainActivity.resolvePlayOutputs` 只读现场选择，删除“非空闲时沿用上次会话输出”的分支。
- `PlayerViewModel.applyOutputs` 在未播放时也把选择映射进 `PlayerStateHolder`（补齐设备名与模式），播放页与输出页立即一致。
- `RadioApplication.restoreLastSession` 输出优先取现场选择，会话快照仅兜底。
- `ScheduleEditorSheet` 新建任务默认沿用现场输出，其次才回退默认设备。

### 验证
- 新增 `OutputSelectionRulesTest` 6 项：播放中优先会话输出、空闲/出错显示现场选择、空值回退、活跃状态判定。
- 全量 JVM 单测 166 项通过（0 失败 / 0 跳过）。
- `:app:compileDebugKotlin` 与 `:app:assembleDebug` 通过（AGP 8.13.2 / Kotlin 2.2.0 / JDK 17 / compileSdk 36），产物 `app-debug.apk` 11,363,547 字节。
- `:app:assembleRelease` 通过（R8 混淆 + 资源压缩），`app-release.apk` 3,889,681 字节，SHA-256 `452cd1158094a246df78819162471c8271e6edf0acdb91cae69b7dd8630545c5`。
- 签名校验：`apksigner verify` 通过，证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.4.0 同一密钥。

### 发布
- GitHub Release：https://github.com/lj-k/xiaomisound_driver/releases/tag/v0.4.1（tag 指向 `203617f`，资产 `app-release.apk` 3,889,681 字节）

### 特别说明
- 初稿曾写“环境无 Android SDK、未执行构建”和“没有 signing.properties 与签名证书”，两者都是当时的判断：SDK 需现场安装，证书则一直加密存放在 pre-release `v0.1.2-keys`（解密与放置步骤已写入 `AGENTS.md`）。现已取回证书完成正式签名构建，结论以本节实测为准。

## 0.4.0 (2026-12-19)

### 新增
- 定时渐进音量：任务编辑页可设置“音量渐进（秒）”（0~300，默认关闭），触发时音量从 0 线性提升到任务音量
- 本机、小米妙播、DLNA 输出同步渐进；暂停/停止/切台/手动调音量立即取消渐进，暂停时直接落到目标音量
- 任务卡片显示“渐进 N 秒”；数据库升级到 v5（`fadeInSeconds`，4→5 迁移）

### 验证
- 新增 `VolumeFade` 11 项与数据库 4→5 迁移 1 项测试，全量 JVM 单测 160 项通过（0 失败 / 0 跳过）

### 构建
- versionCode=400 / versionName=0.4.0
- 正式签名 Release：`app-release.apk` 3,888,037 字节，SHA-256 `33148b7a28fc93b1997d00815a5c771d878865ab7c1493f55af95a983aa4e2c5`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`

## 0.3.7 (2026-12-17)

### 新增
- 妙播矩阵连接失败自动重试：最多 3 次，间隔 2s/3s，降低瞬时 Broken pipe / RTSP 握手中断导致的定时无声
- 每次尝试记录设备、耗时、错误与下次等待；成功记录第几次与耗时
- 首音日志：`首音就绪：距播放请求 Xms（预缓冲流=…）`；矩阵建立日志补充总耗时
- 定时触发日志补充任务音量与预缓冲分钟数

### 说明
- 用户日志来自 0.3.4：状态误判、延迟流发送空档、上游低速不重连、失败回退手机扬声器分别已在 0.3.5/0.3.6 修复
- 本次针对妙播瞬时失败补充重试与观测日志

### 构建
- versionCode=307 / versionName=0.3.7
- 全量 JVM 单测 148 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,886,153 字节，SHA-256 `1a914b7515326b6c034c4e47e64916370792571cf5f86589acfdca8f53a4b75f`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`

## 0.3.6 (2026-12-16)

### 变更
- 矩阵播放失败时不再自动回退手机扬声器：妙播连接失败只屏蔽失败的妙播设备，已选的本机/DLNA 继续播放
- DLNA 继续按设备逐个判定，失败设备剔除、其余保留
- 所有输出均失败时置 ERROR 并提示“输出设备不可用”，不静默改手机播放
- ERROR 状态保留本次尝试的输出列表与 activeOutputs，按播放重试仍连接原设备
- 删除 `playLocal`，本地输出统一走矩阵路径；只有显式选择本机时才从手机出声

### 日志
- 新增：`已屏蔽妙播设备：<设备名>（<错误>）`、`所有输出设备均失败，已屏蔽全部输出且不回退手机扬声器：<明细>`、`已屏蔽设备/原因：<明细>`

### 构建
- versionCode=306 / versionName=0.3.6
- 全量 JVM 单测 144 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,885,165 字节，SHA-256 `8ff9042521d8d51faab81f716e9cca83e6de931be83539371b53723b06a1683d`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`

## 0.3.5 (2026-12-16)

### 修复
- 引擎建立完成后的状态以播放器真实 READY 为准，不再把正在播放误置为 BUFFERING，避免看门狗每 45 秒反复重启
- 卡顿判定在 BUFFERING 但播放位置前进时不触发，杜绝“位置在走却被判定卡顿”
- 延迟流发送改为 ≤500ms 小分片匀速输出，消除旧节流一次睡约 20 秒导致客户端 Broken pipe 的问题
- 预缓冲上游连续 60 秒平均速率低于 max(1KB/s, 名义码率/10) 时强制重连，修复“10 分钟仅录制 178KB 但不重连”
- MiPlay 矩阵失败日志补充设备数与耗时，失败后回退手机扬声器且不再反复重启

### 新增
- `PlaybackFlowPolicy`：`PacingThrottle`、`UpstreamRateMonitor`、`PlaybackStatusResolver` 纯逻辑
- 日志：每分钟录制统计、发送实测码率与分片大小、低速强制重连原因
- 新增 15 项单测（全量 144 项）

### 构建
- versionCode=305 / versionName=0.3.5
- 全量 JVM 单测 144 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,885,549 字节，SHA-256 `401f86b3b57ce5d8015adc5f1f8eb37d17bbee3a69f25f3b2712d31fc8f61a85`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`

## 0.3.4 (2026-12-15)

### 修复
- 定时任务触发时按任务保存的输出矩阵播放，不再被“输出”页当前选择覆盖
- 复用当前播放的条件收紧为“同电台 + 正在播放/缓冲/连接 + 输出完全一致”；恢复的暂停态一律按任务输出重新拉起
- 触发日志记录任务输出与当前输出，便于核对

### 新增
- `ScheduleOutputResolver`：输出还原与复用判定纯逻辑，配套 7 项单元测试（全量 129 项）

### 构建
- versionCode=304 / versionName=0.3.4
- 全量 JVM 单测 129 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,884,125 字节，SHA-256 `c5e6fb02769774e2f329e7c2ecedbeb9192fd7f7716232e0a23e3dc3698aaf12`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`

## 0.3.3 (2026-12-14)

### 变更
- 预缓冲改为固定容量 FIFO 环形缓冲：容量 = 预缓冲分钟数 + 2 分钟余量（3~90 分钟），写满覆盖最旧数据，长时间播放不再无限增长
- 播放端追上写入端时按实时速率继续播放，上游存活时延迟流与实时流无断点衔接
- 缓冲耗尽且上游 20 秒无新数据时主动结束延迟流，播放器立即切换实时流重连，不再无限停在缓冲中
- 播放器延迟流结束/出错时直接切实时流，不进入 IDLE/ERROR
- 日志文件改为 2×5MB 循环上限（总约 10MB），导出包含滚动文件 + 主文件完整日志
- 新增预缓冲启动容量、客户端连接、30 秒发送统计、落后跳转、耗尽关闭、播放状态变化、每 60 秒播放详情等日志

### 新增
- `TimeshiftWindow`：环形缓冲位置/容量/延迟纯逻辑，新增 18 项单元测试（全量 122 项）

### 构建
- versionCode=303 / versionName=0.3.3
- 全量 JVM 单测 122 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,883,469 字节，SHA-256 `2668f6c2644fee96e63b235631770bf679fd1bb3d6c4aca25a5d1bc6ce564952`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`
- Debug APK 11,503,889 字节

## 0.3.2 (2026-12-14)

### 修复
- 定时预缓冲断流不再整体作废：录制端按 1/2/4/8/10 秒退避自动重连，单次上游超时后已录缓冲仍可用于到点播放
- 预缓冲可用性判定改为“缓冲文件已有数据即可用”，不再因一次录制异常静默回退实时流
- 预缓冲不可用时记录已录制字节数、relay 状态与电台匹配情况，便于定位
- 播放卡顿自恢复：BUFFERING 超过 45 秒或播放位置 60 秒不前进时自动重启播放；60 秒冷却、15 分钟最多 2 次，超限提示手动重试
- 播放器增加 `C.WAKE_MODE_NETWORK` 唤醒锁，降低锁屏/后台播放被系统休眠中断的概率
- 预缓冲停止时主动关闭全部客户端连接，避免写阻塞导致的协程/FD 泄漏；监听异常记录日志并退避，防止忙循环
- 出错状态下按播放键（含通知/媒体会话）改为重试当前电台；引擎重建时优先复用仍在录制的延迟流

### 新增
- `PlaybackRecoveryPolicy`：`ReconnectBackoff`、`StallDetector` 与 `StallRecoveryBudget` 纯逻辑，配套 12 项单元测试

### 构建
- versionCode=302 / versionName=0.3.2
- 全量 JVM 单测 104 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,880,005 字节，SHA-256 `ea235df84ee282df25613859552b810e81226160f00b2dece287227ef973ae17`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`
- Debug APK 11,487,207 字节

## 0.3.1 (2026-12-13)

### 新增
- 记住上次播放：持久化电台、输出矩阵、音量与状态；重新打开 App 恢复为暂停态，点击播放继续
- 底栏新增“输出”标签：合并设备管理、扫描、多选输出、系统小米妙播与蓝牙入口
- 输出页按“本机（扬声器/听筒）/蓝牙/小米音箱/DLNA/其他”分组，分割线区分
- 每行前勾选是否播放，后选择声道；本机扬声器、听筒、蓝牙互斥
- 扫描发现设备可保存；设备支持备注、属性查看、设为默认与删除

### 变更
- 播放页输出设备入口改为跳转“输出”标签
- 定时任务输出选择同步支持本机扬声器/听筒/蓝牙与多声道

### 构建
- versionCode=301 / versionName=0.3.1
- 单元测试 92 项通过（0 失败 / 0 跳过）
- 正式签名 Release：`app-release.apk` 3,877,325 字节，SHA-256 `ebe7e90eaa4309c32de592b2494f83a9a70a7cbf7ded26455ad8838f86d0d839`；证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`
- Debug APK 11,332,831 字节


## 0.3.0 (2026-12-13)

### 新增
- 矩阵播放：播放页与定时任务可同时勾选多个输出设备；本地、妙播与多个 DLNA 音箱可并行输出
- 声道选择：本地与小米妙播输出可选“原始立体声 / 仅左声道 / 仅右声道 / 左右混合”，妙播按设备下发独立声道路由
- 定时任务多输出持久化：`schedule_tasks.outputsSpec`（数据库 v4，3→4 迁移），定时触发时按多设备矩阵播放
- 批量连接测试按 CPU 核心数与整机内存动态调整并发（4~16，且不超过待测数量），日志记录实际并发度
- 新增音频源：Radio Paradise（6 频道）、OnlyHit（5 频道）、Radio Swiss（Jazz/Pop/Classic）
- 播放页设备选择改为“选择输出设备（可多选）”，保留系统小米妙播、蓝牙输出与设备管理入口

### 变更
- 音频源页右下角“+”移除，改为右上角三点菜单“添加电台”
- 定时页右下角“+”移除，改为工具栏动作按钮，位于三点溢出菜单左侧
- 定时任务编辑页“保存”右侧新增“取消”按钮，关闭编辑页且不保存

### 日志检查（0.2.0 → 0.3.0）
- 0.2.0 日志无崩溃、无 ANR；分页读取与定时妙播设备修复工作正常
- 主要告警为外部网络不可达：图标加载超时、节目单页面连接失败、FM365 一次 SocketTimeout，属于网络环境/目标站点问题

### 限制
- DLNA 输出仍转发原始压缩流，无法在服务端拆分声道；声道选择仅对本地与小米妙播生效，DLNA 按原始立体声播放
- 多设备矩阵播放与多声道路由未在真机验证（当前环境无 Android 设备）

### 构建
- versionCode=300 / versionName=0.3.0
- JVM 单测：91 项全部通过（0 失败/0 跳过）
- Release APK：3,874,453 字节（约 3.69MB），SHA256 `bb885ee5076d544ae6fac97b6701f0c92a57679bbcbed2157b097e0564220e2f`
- 签名：RSA 2048，CN=XiaomiSoundDriver，证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.1.0~0.2.0 一致
- `apksigner` 验证通过，`zipalign -c 4` 通过；versionCode=300、versionName=0.3.0、targetSdk=36、minSdk=24


## 0.2.0 (2026-12-12)

### 修复
- 电台介绍只保留真实背景：删除“可在本应用中直接收听；实际节目以电台播出为准。”固定结尾，不再复述标签中已有的风格、语言、国家与台名；查不到公司/主持人/节目资料时保持为空
- 删除 `StationDescriptionGenerator` 自动生成逻辑；播放页无介绍时显示“暂无介绍”
- 历史数据库一次性清理旧版自动生成的介绍（保留真实简介）；内置种子升级到 v2，清理 3907 条生成介绍，保留 SomaFM 等 51 条真实简介
- 风格备注删除“该风格的电台节目”兜底文案，未知风格备注留空
- 修复批量扫描/导入电台后闪退：日志中 `Couldn't read row 887/890, col 0 from CursorWindow`。电台整表读取改为 300 行分页，`observeAll` 使用轻量计数触发；导入、种子合并、库整理、数据库导出均改为分页读取
- 修复定时页新增任务选择小米音箱报“无法找到 DLNA 地址”：输出设备允许小米妙播直连设备（无 DLNA 控制地址），默认设备回填同步放宽；提示改为“缺少可用的投放方式（DLNA 或小米妙播）”

### 变更
- 基于 `android-0.1` 最新提交（c161895）创建 `android-0.2` 分支
- versionCode=200 / versionName=0.2.0

### 构建
- versionCode=200 / versionName=0.2.0
- JVM 单测：79 项全部通过（0 失败/0 跳过），新增种子资源校验、妙播设备定时资格与未知风格备注用例
- Release APK：3,864,809 字节（约 3.69MB），SHA256 `41f93abb80d7fef1fe4d726d0bad5c975afdb6c6f49fe34818d47f3eb7cc8925`
- 签名：RSA 2048，CN=XiaomiSoundDriver，证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`，与 0.1.0~0.1.8 一致
- `apksigner verify`：v2 签名通过；`zipalign -c 4` 通过；`aapt` 校验 versionCode=200、versionName=0.2.0、targetSdk=36、minSdk=24


## 0.1.8 (2026-12-11)

### 修复
- 风格下拉不再出现俄语、阿拉伯语、波斯语等外文写法：补齐 `поп/ретро/танцевальная музыка/اسلامي/القرآن/volksmusik schlager/worship` 等别名归并到中文主词
- 风格归一化增加中英文白名单，无法归并且非中英文的写法（如 `гачи`）不再进入风格列表；展示层兜底为“其他”
- 补充外文语言名/地名/台名噪声（`español`、`bogotá`、`radio fórmula` 等），避免误入风格

### 新增
- 风格下拉每项右侧显示一句话小字备注，小字 8sp（主词 16sp 的一半），最多两行，下拉项行高保持 48dp 不变
- 备注统一写入近义词库 `TagNormalizer.GENRE_NOTES`，风格列表加载时通过 `genreNote()` 自动带出；音频源页与定时选台弹窗共用
- 新增 `NoteChoiceAdapter` 与 `item_filter_choice.xml`，供地区/语言/风格/状态/来源下拉复用

### 构建
- versionCode=108 / versionName=0.1.8
- JVM 单测：76 项全部通过（0 失败/0 跳过），新增外文归并/过滤/备注 3 项
- Release APK：3,914,997 字节（约 3.73MB），SHA256 `6ab61801b2926f14c4e9500446e53c2ad7e6c08f4b2f4c06426551ef7ecc5357`
- 签名：RSA 2048，CN=XiaomiSoundDriver，与 0.1.0~0.1.7 一致

## 0.1.7 (2026-12-11)

### 新增
- 小米妙播（MiPlay）App 内直投（实验）：新增 `:miplay-core` 模块，构建时直接同步 `third_party/miplayforwindows/android` 的上游 `miplay/` 源码，保持更新能力
- ExoPlayer PCM 分流：Sonic 重采样到 48kHz，`TeeAudioProcessor` 复制 PCM 到 MiPlay 会话；本地默认静音，失败自动恢复手机播放
- MiPlay mDNS 发现（`_mi-connect._udp`、`_lyra-mdns._udp`）接入统一扫描，设备能力标识 `miplay`；设备管理显示“小米妙播直连”
- 统一投放新增 `CastProtocol.MIPLAY` 与 `CastRoute.MiPlay`；播放/暂停/停止/音量复用 MiPlay 会话控制
- 新增 `MiPlayPcmSink`、`MiPlayRenderersFactory`、`MiPlayEngine`、`MiPlayDiscovery`，上游代码只通过 Gradle Sync 读取，主仓库不复制

### 说明
- MiPlay 私有协议仅在 LX06 固件 1.94.13 上由上游实听验证；其他型号/固件需真机测试
- 本版本无真机验证；若连接/鉴权失败，自动回退手机本地播放并提示原因
- 本地播放默认静音以避免与音箱重复出声；投送失败后恢复本地音量
- 上游代码无许可证但已获作者授权；仍需评估小米协议/服务条款

### 构建
- versionCode=107 / versionName=0.1.7
- JVM 单测：73 项全部通过（0 失败/0 跳过），新增 `miplayChannelIsPlayableDirect`
- Release APK：3,907,033 字节（约 3.73MB），SHA256 `cf59a6477cfff532d20c3c883bc31a2edd911e36a670a3c9859a45500eed98db`
- 签名：RSA 2048，CN=XiaomiSoundDriver，与 0.1.0~0.1.6 一致（证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`）

## 0.1.6 (2026-12-11)

### 新增
- 统一投放模块 `casting/`：`CastProtocol`（DLNA/AirPlay/MiIO/系统妙播/蓝牙/MiXPlay）、`CastDevice`、`CastDiscovery`、`CastRouter`、`SystemMiPlayController`、`BluetoothCastController`
- 扫描结果映射为统一投放设备并写入日志（协议、可投性、原因）；设备列表区分“仅 AirPlay”“仅小米妙播”“无 DLNA”
- 播放页设备选择新增“系统小米妙播”“蓝牙输出”；妙播入口区分成功、系统不支持、无权限（-2）与异常，并给出对应引导
- 新增 submodule：`Zx55/MiPlay`、`loyoi/myplay`、`SUlTlUS/openMiPlay`、`ZrimYoung/FusionPlay`；分析见 `doc/refactor/research/08_多协议投放项目分析与统一投放模块设计.md`

### 说明
- 本地 MiPlay/AirPlay 发送端尚未接入：`openMiPlay` 未声明许可证；`fusionplay-miplay-sdk` 与 `FusionPlay` 是 AGPL 接收端；`Zx55/MiPlay` 是 Python 服务端；`MiXPlay` 为专有软件
- 当前可用投放：DLNA（旧音箱）、系统小米妙播（HyperOS + MediaSession）、蓝牙（系统路由）
- 新增 5 项统一投放单测

### 研究（未发布）
- 新增 `SUlTlUS/MiPlayForWindows`、`rosienosiesie/FusionPlay-Android`、`Para-Ecoli/miplay-bridge`、`DjangoAILab/CastFabric` 子模块。
- 关键发现：MiPlayForWindows 含完整 Android Kotlin MiPlay 发送端，但仓库未声明许可证，不能直接复制/编译。
- CastFabric 为 MIT 服务端网关，提供 `/api/v1/playback/url` 等接口，可作为新音箱的外部投放网关。
- 官方妙播 SDK 需开发者平台权限；未授权时 `openRoutePicker()` 返回 -2。
- 详见 `doc/refactor/research/09_补充多协议项目分析与官方妙播API.md`。
- 作者授权确认后可 App 内直投：MiPlayForWindows Android 核心可移植，替换系统音频捕获为 ExoPlayer PCM；官方 SDK 与开源发送端对比见 `doc/refactor/research/10_官方妙播SDK与开源发送端对比及集成方案.md`。

### 构建
- versionCode=106 / versionName=0.1.6
- JVM 单测 72 项全部通过（0 失败/0 跳过），新增 5 项统一投放映射/路由测试
- Release APK 3,840,613 字节（约 3.66MB），SHA256 `fb1caa0b71080b83559597655d93a1e3df8b1ce39e5c95a92005fa63e44f1fc4`
- 签名：RSA 2048，CN=XiaomiSoundDriver（证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`），与 0.1.0~0.1.5 一致

## 0.1.5 (2026-12-10)

### 新增
- 定时任务可配置预缓冲分钟数（0~60，默认 2）：提前 N 分钟启动并持续录制串流到本地，到点播放延迟 N 分钟的音频；网络卡顿小于 N 分钟时不中断
- `TimeshiftRelay` 磁盘延迟流：按实测码率节流发送，持有唤醒锁保证锁屏预缓冲持续；停止/切台自动删除缓冲文件
- 内置电台种子：由上传的 4681 台数据库去重为 3958 台，首次启动/升级导入；为每台电台生成中文介绍
- 播放页新增“关于此电台”介绍与“节目单”卡片：显示节目单/官网地址，播放中每 10 分钟自动抓取节目表，支持手动刷新与打开浏览器
- `ProgramGuideFetcher`：提取含时间的节目条目，首页无节目表时自动跟随“节目单/节目表”链接抓取二级页面
- 数据库 v3：`schedule_tasks.preloadMinutes`、`radio_sources.programUrl`

### 修复
- 音频源列表取消收藏/最近播放动态排序，DAO 与筛选引擎统一按名称固定升序
- 搜索键盘弹出时底栏三个标签上移/布局压缩：窗口改为 `adjustNothing`，Insets 不叠加 IME 高度
- 扫描到多台设备但列表只显示一台：展示全部已保存与扫描发现的设备
- 无 DLNA 控制地址的提示未写日志：设备管理页与播放页设备选择均写入 `AppLog.w`
- 标签词库补齐上传数据库中的语言/风格别名；国家字段拒绝“中文/英语/新闻”等语言或风格词；过滤码率、频率、省份与台名标签
- 旧库一次性去重整理：删除占位台、合并同名同国家重复台，删除前重定向定时任务

### 研究（未发布）
- 新增 `third_party/MiPlay`、`third_party/MiXPlay` git submodule 与 `doc/refactor/research/07_MiPlay_MiXPlay项目分析.md`。
- 结论：MiPlay 仓库与小米妙播无关；MiXPlay 为专有服务端，只能通过 HTTP API 作为外部网关，不能嵌入 APK。

### 构建
- versionCode=105 / versionName=0.1.5
- JVM 单测 67 项全部通过（0 失败/0 跳过），新增语言别名、风格归并与固定排序断言
- Release APK 3,838,397 字节（约 3.66MB），SHA256 `1cb173de57b29c3cb2143962929df02e2302d9278dfe8d8b3fe62cbcdcad2769`
- 签名：RSA 2048，CN=XiaomiSoundDriver（证书 SHA-256 `cf6bf78550302c7e96d3f0113e02233021f24365a86cfd08bd8c3ae4a75aeb36`），与 0.1.0~0.1.4 一致
- 内置数据：`assets/seed_stations.json`（AAPT 自动解压自 `.json.gz`）3958 台，种子版本 1

## 0.1.4 (2026-12-10)

### 新增
- 导出数据库：音频源、标签（country/language/genre/tag）、连通性测试结果导出为 SQLite `.db`，保存到“下载/XiaomiSoundDriver”
- 运行日志直接保存到系统默认下载文件夹（Android 10+ MediaStore，Android 9- 申请存储权限），保留分享入口
- 音箱发现增强：新增 AirPlay/Bonjour（`_airplay._tcp`、`_raop._tcp`）、MiOT（`_miot._udp`）通道；SSDP 增加 `upnp:rootdevice`/`ssdp:all`；MiIO 增加子网定向广播与 /24 扫描
- 播放页设备选择新增“小米妙播 / 系统输出”：HyperOS 内置妙播 SDK 可用时直接打开选择器，否则提示从控制中心/通知栏媒体输出选择

### 修复
- 音频源搜索框弹出键盘时 FAB 上浮遮挡筛选标签：键盘/搜索聚焦时隐藏 FAB，并设置 adjustResize
- 音频源点击播放后条目消失：播放更新 lastPlayedAt 触发重排时自动滚动到该条目
- 快速切换电台时旧播放任务取消被当作失败提示“p1 was cancelled”
- HTTP 404/403 音频流显示原始错误码：改为“音频流地址失效（服务器返回错误）”
- 日志中 Radio Browser 反复超时/DNS 失败：增加公共镜像、DNS 熔断与主机缓存失效
- 启动自动更新与手动更新并发重复请求：新增全局 UpdateGate 互斥
- 大量失效图标反复 6 秒超时：限制并发 4、超时降至 3/5 秒、失败负缓存

### 构建
- versionCode=104 / versionName=0.1.4
- JVM 单测 64 项全部通过（0 失败）
- Release APK 3,466,912 字节（约 3.31MB），SHA256 `fcc722591eb632dcd05411de2ba1827cdab875b95d27e73ec51ee5b6b9d634d9`
- 签名：RSA 2048，CN=XiaomiSoundDriver，与 0.1.0~0.1.3 一致

## 0.1.3 (2026-12-10)

### 新增
- 标签同义词库：实际拉取 Radio Browser 5000 台站、237 个国家写法、620 种语言写法与热门标签后整理；国家 235 条主映射 + 常用别名/ISO 代码，语言 247 条别名，风格 172 条别名 + 关键词规则
- 导入音频源时自动归一化国家/语言/风格；历史数据在筛选与列表展示时同样归一化，China/中国、USA/United States、american english/english 等合并为一个主词
- 音频源筛选表头改为单行等宽 5 项，下拉弹层保持 280dp，无需左右滑动
- 收藏/取消收藏后自动滚动到该条目，重排不再“消失”
- 精确闹钟状态区分“已授权 / 未授权 / 无法读取”，支持系统广播、返回页面、手动重试三种刷新方式
- 小组件修复：AppWidgetProvider 改为 exported，RemoteViews 移除主题属性，使用 PNG 图标，2x2 按钮缩小
- 红米K60U 超级岛：按澎湃OS官方媒体通知规范补齐 MediaSession/PlaybackState/MediaStyle/大图/标准动作，媒体通知自动上岛展示播放卡片
- 私钥加密备份：AES-256-CBC + PBKDF2 20万次，发布到 pre-release `v0.1.2-keys`

### 修复
- 4481 条音频源时“全部 xxx”计数停在三百多：导入改为单事务、批量检测改为 3 次批量写，列表与分面在后台一次计算，计数与列表同步
- 筛选计算从主线程移到 Dispatchers.Default，并增加语言/风格令牌缓存与单遍分面统计
- 小组件在桌面载入时报“载入窗口小部件时出现问题”
- 定时页精确闹钟提示授权后不消失、无法区分系统读取失败
- 继续播放时媒体通知动作图标缺失、缺少大图与媒体分类，导致超级岛不展示播放卡片

### 构建
- versionCode=103 / versionName=0.1.3
- JVM 单测 64 项全部通过（0 失败）
- Release APK 3,454,996 字节（约 3.29MB），SHA256 `e05af32b22a55f3af704b2cef5dd7c3a1ef51f6adf4979978ef404fe2a8dacd1`
- 签名：RSA 2048，CN=XiaomiSoundDriver；targetSdk=36 / minSdk=24

## 0.1.2 (2026-12-10)

### 新增
- 桌面小组件新增“定时”按钮：点击打开新建定时窗口，自动预填当前播放的电台与输出设备
- 小组件“播放/暂停”在空闲时续播上次电台，并沿用上次输出设备（含小爱音箱）
- 自动启动保持：开机/时间变更/应用升级/精确闹钟授权变化后通过 goAsync 恢复全部定时；精确闹钟改用 setAlarmClock；开机复位小组件状态
- 定时页菜单新增“后台运行/自启动设置”，直达澎湃OS/MIUI 应用详情页
- 日志持久化增强：重启后恢复历史日志，导出文件附带崩溃记录，清空时同步删除崩溃文件
- 新增 29 项边界单测（总计 60 项）：播放列表 BOM/CRLF/相对路径/PLS 大小写与空值、Icecast CDATA/数字实体、时间跨天与自定义星期、筛选组合/拆分/排序、迁移保留设备与 URL 大小写

### 修复
- DLNA 控制 SOAP 在主线程执行导致投播失败/ANR：改为 IO 线程执行
- 定时开始后编辑/开关任务会丢失本轮停止闹钟，导致播放不停：持久化本轮停止点并在编辑时保留
- 闹钟迟到触发按实际时间计算停止，可能连播近 24 小时：改为按计划开始时间计算，超过停止点直接跳过
- 预缓冲以音量 0 启动后任务被禁用/删除会静音常驻：撤销预缓冲并恢复原音量
- 正在播放其他内容时提前 2 分钟预缓冲会打断当前播放：检测到占用时跳过预缓冲
- 定时停止会误杀用户后来切换的电台：仅当当前音源属于该任务时才停止
- “仅一次”任务过期后仍显示启用但永不触发：保存时拦截并提示；历史过期任务自动禁用并记录
- 点击电台时被默认音箱覆盖用户选择的“手机本地”：新增输出设备记忆
- Android 13+ 未声明 NEARBY_WIFI_DEVICES/定位权限导致搜不到音箱：补齐权限并按版本申请；首次启动无设备自动扫描；mDNS resolve 串行化
- 定时编辑旋转后选台回调丢失、草稿丢失、双击保存重复插入：FragmentResult 回传、草稿恢复、保存防抖与加载态校验
- 批量连接测试忽略当前筛选：改为仅检测筛选结果
- 更新源进行中重复点击无反馈：给出“正在更新，请稍候”提示
- 音频源列表长按无菜单：长按等同“更多”
- 播放列表解析：支持 UTF-8 BOM、CRLF、无斜杠相对路径；PLS 支持大写键/等号空格/空值跳过
- Icecast 数字实体（如 `&#38;`）被丢弃：正确解码
- 来源筛选大小写不一致：改为忽略大小写
- 应用图标固定白色在浅色背景不可见：改为深色填充（通知栏仍由系统着色）
- 电台“更多”按钮无障碍描述误写为“添加为定时任务”：修正
- 恢复播放时引擎已释放仍显示播放中：自动重新拉流

### 构建
- versionCode=102 / versionName=0.1.2
- JVM 单测 60 项全部通过（0 失败）
- Release APK 3,311,182 字节（约 3.16MB），SHA256 `ddffb7c5a0bae290dd809d67c9e80c8d05f3c7b634e8ce414e3f5e8d635a3d89`
- 签名：RSA 2048，CN=XiaomiSoundDriver；targetSdk=36 / minSdk=24

## 0.1.1 (2026-12-10)

### 新增
- 应用更名：小爱音箱驱动器 / XiaomisoundDriver
- 音频源全面扩充：Radio Browser 全球/多语言/多风格、Icecast 目录、SomaFM 加入，共 9 个 Provider；每日自动更新，版本升级后强制刷新一次
- 定时任务开始前 2 分钟静音预缓冲，到点恢复任务音量并播放
- 音频源下拉筛选显示匹配计数；“全部”也显示数量
- 筛选选项随当前结果动态变化：0 项隐藏，已选项保留末尾便于清除
- 右上菜单“更新拉取音频源”（全部/中文/全球/新闻/音乐）与“批量连接测试”

### 修复
- 三个 Tab、设备管理、日志页顶部标题被状态栏遮挡（Insets 改施加到 AppBarLayout/根布局）
- “电台源”标签更名为“音频源”
- 多语言标签拆分：`chinese,japanese` 拆为中文、日语独立选项
- 语言/风格下拉框加宽到 116~148dp，下拉 280dp，避免文案截断
- 风格筛选同时匹配分类与标签串，覆盖更全

### 构建
- versionCode=101 / versionName=0.1.1
- Release APK 3,302,690 字节（约 3.15MB），SHA256 `956508f96f63219f621dca7c02ff68a3521ffe02316b445f6d3a83ed211f1c7a`
- JVM 单测 31 项通过（新增 DirectoryParsers、动态分面计数用例）

## 0.1.0 (2026-12-10) — 全量重构

### 新增
- 新建 `android-0.1` 分支并完成全量重构（单 Activity + 3 Tab，MVVM + Room + StateFlow）
- 小爱音箱发现改为 SSDP + mDNS + UDP54321 三通道并行，扫描时持有 MulticastLock/WifiLock，失败给出分通道原因
- 新增 DLNA/UPnP AVTransport 播放（SetAVTransportURI/Play/Stop/SetVolume），无需小米账号与 Token
- 新增手机内嵌局域网 HTTP 中继（绑定 WiFi IP、随机 token、Range 透传、单客户端）
- 新增 5 个站点数据源：WangRoyal、Pudone、RadioBunny、FM365、AiFM（AiFM 回退 RB 中文源并说明）
- 电台筛选：地区/语言/风格/连接状态/来源 5 个下拉 + 收藏 + 搜索，AND 组合、可清空、结果数
- 电台点击→播放器自动播放并同步当前电台；播放器“选择电台”进入选择模式
- “添加为定时任务”预填当前电台与输出设备；定时选台弹窗支持搜索/筛选
- 定时卡片展示名称、电台、设备、起止时间、重复规则、启用、下次触发、最近执行结果
- 运行日志：内存环形缓冲 + 文件滚动 + 崩溃捕获 + 一键导出分享
- 桌面小组件（4x1 / 2x2 两个 Provider）+ 澎湃OS 焦点通知参数（可降级）
- Room v2 迁移（1→2）：增量加列、重复 streamUrl 去重、定时引用重定向、唯一索引

### 修复
- 版本号与代码联动：versionCode=100 / versionName=0.1.0，文档与 Changelog 同步
- 顶部标题与状态栏冲突：edge-to-edge + WindowInsets，标题不再进入状态栏
- 右上角菜单空白：菜单改为 Activity 统一管理，按 Tab 注入且全部可点击
- 点击电台闪退：播放流程统一异常捕获、sessionId 防竞态、错误提示不崩溃
- 播放页选择电台按钮无效：改为跳转电台源选择模式并回传播放
- 定时新增默认 sourceId=1 的错误：改为显式选台/预填
- 定时时间计算：仅一次/工作日/周末/自定义/跨天停止修正并有单元测试

### 构建与发布
- 工具链：Gradle 8.14 + AGP 8.13.2 + Kotlin 2.2.0 + KSP 2.2.0-2.0.2 + JDK17
- compileSdk/targetSdk=36（Android 16），minSdk=24
- R8 混淆 + 资源收缩，release APK 3,289,698 字节（约 3.14MB；0.0.1 为 8.0MB）
- 签名：RSA 2048（`app/release-key.jks`，不进入版本库）
- 校验：versionCode=100 / versionName=0.1.0 / targetSdk=36 / minSdk=24；SHA256 `cda0244965bd4c9e671452531ee39f798e93cdae3b7b7121efc7c1a1ab80be6e`
- 单元测试 26 项通过（含 Room 1→2 迁移 SQL 验证）
- 接入 MediaSessionCompat + MediaStyle 通知；新增 AudioFocusManager（DLNA）

### 文档
- 新增 `doc/refactor/06_性能优化方案.md`（0.1.0）：性能目标、基线方法与证据、12类瓶颈、19项分级优化、APK结构预算、真机矩阵与回归门禁
- 新增 `doc/refactor/06_评审报告_测试方案.md`（0.1.0）：7项指定议题评审（0通过/5部分/2不通过）、G1~G11覆盖缺口、19项必修（PF-1~PF-10、T-1~T-9）

### 已知问题
- DLNA 需在“小爱音箱 App”开启 DLNA，部分型号（Play/万能遥控版）官方不支持
- HLS 流回退手机本地播放
- SHOUTcast 公共 API 404，已移除
- 未接入 MediaSession；无真机自动化测试
- 覆盖安装需与旧版相同签名；旧密钥未入库

## 0.0.2 (2026-12-10)
### 需求变更
- 记录用户 2026-12-10 提出的 12 项缺陷/需求与全量重构要求
- 新增 5 个网络电台站点数据源需求
- 明确 Android 16（API 36）与澎湃OS3 优化、APK 体积、GitHub Release 要求

## 0.0.1 (2026-12-09)
### 新增功能
- 初始化 Android 项目结构（Kotlin + Gradle 8.5 + Room）
- 创建 android-dev 开发分支
- 搭建 Room 数据库（radio_sources, speaker_devices, schedule_tasks 三张表）
- 实现局域网小爱音箱自动发现（Android NsdManager mDNS）
- 实现 MiIO 协议客户端（UDP 握手、AES-CBC 加密、play_url/stop/set_volume 方法）
- 实现统一播放器（本地 Media3 ExoPlayer + 小爱音箱 MiIO 播放）
- 实现前台播放服务（PlaybackService + 通知栏控制）
- 实现音频源在线获取（Radio Browser API、SHOUTcast API）
- 实现播放列表解析（m3u/m3u8/pls 格式）
- 实现批量连接可行性检测
- 实现定时播放调度（AlarmManager + BootReceiver）
- 实现底部三标签导航 UI（音频源/播放器/定时）
- 创建完整 ViewModel 层和 Adapter 层
- 添加 Material Components 主题（小米橙色主色调）

### Release 构建
- 构建工具链：Gradle 8.5 + AGP 8.2.2 + Kotlin 1.9.22
- 目标 SDK：34 (Android 14)
- 最低 SDK：24 (Android 7.0)
- Release APK 大小：8.0MB
- 签名：RSA 2048-bit（自签名）
- 输出路径：app/build/outputs/apk/release/app-release.apk

### 构建过程修复
- 解决外部依赖解析问题，移除不可用库改用自研实现
- 解决 Kotlin DSL、Material、ConstraintLayout、Flow、Compose 相关编译问题
- 优化 Gradle 内存配置适配沙箱环境

### 已知限制
- MiIO Token 需用户手动填写，本地 play_url 实际不可用
- 首次运行需授予位置/附近设备/通知权限
- Android 12+ 需允许精确闹钟
- Release 未启用 R8 代码收缩
