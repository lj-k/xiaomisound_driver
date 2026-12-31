package com.radio.xiaomiapp.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.casting.MiPlayEngine
import com.radio.xiaomiapp.casting.MiPlayPcmSink
import com.radio.xiaomiapp.casting.MiPlayRenderersFactory
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.util.DeviceDiagnostics
import com.radio.xiaomiapp.core.util.PlaybackBufferPolicy
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.DlnaClient
import com.radio.xiaomiapp.scheduler.ScheduleBackupPolicy
import com.radio.xiaomiapp.sources.PlaylistParser
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.widget.RadioWidgetProvider
import com.suitius.dlnacast.audio.AudioChannelRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放前台服务：本地 ExoPlayer、DLNA 与小米妙播的矩阵播放。
 * 0.3.0：支持同时选择多个输出设备；小米妙播与本地可按声道路由。
 * 0.3.2：播放卡顿自动恢复、网络唤醒锁、预缓冲断流重连。
 * 0.3.3：预缓冲延迟流结束/出错时无缝切换实时流，并补充播放详情日志。
 * 0.3.5：引擎建立完成后以播放器真实状态判定播放/缓冲，避免状态被误置为 BUFFERING 触发看门狗空转重启。
 * 0.3.6：矩阵播放失败只屏蔽无法播放的设备，不再回退手机扬声器；全部失败进入 ERROR；仅在用户显式选择本机时手机出声。
 * 0.3.7：妙播矩阵连接最多尝试 3 次（等待 2s/3s），补充首音就绪与矩阵耗时日志，减少瞬时失败导致的无声。
 * 0.4.0：定时开播支持音量渐进（从 0 线性升到任务音量），暂停/停止/切台/手动调音量时取消。
 * 0.4.5：预缓冲期间增加 Wi-Fi 高性能锁；开播前校验已录时长，不足 60 秒改走实时流，
 *        避免被系统冻结后只剩几十秒缓冲、开播即“缓冲中”。
 * 0.4.6：开播判定改为“预缓冲目标 50%（不低于 60 秒）”，避免带着一两百秒缓冲开播后很快耗尽。
 * 0.4.7：补强全链路日志（调度/预缓冲/播放/输出/诊断）。
 * 0.4.8：妙播 PCM 推流改为有界队列 + 后台搬运线程，音箱侧收流变慢时丢帧而不阻塞 ExoPlayer；
 *        远端输出播放期间持有 CPU/Wi-Fi 锁；新增“进度落后/恢复”日志，识别位置不前进的隐性卡死。
 * 0.4.9：改为延迟优先——ExoPlayer 缓冲 15~60 秒、起播 2 秒/重缓冲 3 秒；妙播队列扩到 60 秒，
 *        短时抖动只增加延迟、不丢音；延迟流耗尽 3 秒即切实时流，减少无声等待。
 * 0.4.10：缓冲队列长度改由用户设置的“预缓冲时长 N 分钟”推导（ExoPlayer 上限 N 分钟、
 *        妙播队列 N 分钟），不再硬编码；手动播放不额外等待，仍然立刻出声。
 * 0.4.11：定时任务支持备用输出——主输出一台都没连上时切换一次备用输出，
 *        切换时复用已录好的延迟流（不重连上游）；单设备回退本机也保留预缓冲。
 * 版本：0.4.11
 */
class PlaybackService : Service() {

    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL_ID = "radio_playback"
        private const val NOTIFICATION_ID = 1001
        /** 卡顿看门狗检查间隔 */
        private const val STALL_CHECK_INTERVAL_MS = 5_000L
        /** 自动恢复冷却时间，避免连续重启 */
        private const val STALL_COOLDOWN_MS = 60_000L
        /** 自动恢复滚动窗口 */
        private const val STALL_WINDOW_MS = 15 * 60_000L
        /** 滚动窗口内允许的最大自动恢复次数 */
        private const val STALL_MAX_RECOVERIES = 2
        /** 渐进期间 DLNA 音量下发最小间隔，避免每步都发 SOAP */
        private const val FADE_DLNA_PUSH_INTERVAL_MS = 2_000L
        /** 使用延迟流的秒数下限；实际阈值取“预缓冲目标 50%”与该值的较大者 */
        private const val MIN_TIMESHIFT_SECONDS = 60L
        /** 播放进度采样窗口 */
        private const val PROGRESS_WINDOW_MS = 15_000L
        /** 进度低于该比例视为隐性卡死（位置前进不足墙钟 80%） */
        private const val PROGRESS_MIN_PERCENT = 80L
        /** 切换到备用输出前的引擎释放等待（与既有单设备回退保持一致） */
        private const val BACKUP_SWITCH_DELAY_MS = 120L

        const val ACTION_PLAY = "com.radio.xiaomiapp.action.PLAY"
        const val ACTION_PAUSE = "com.radio.xiaomiapp.action.PAUSE"
        const val ACTION_RESUME = "com.radio.xiaomiapp.action.RESUME"
        const val ACTION_TOGGLE = "com.radio.xiaomiapp.action.TOGGLE"
        const val ACTION_STOP = "com.radio.xiaomiapp.action.STOP"
        const val ACTION_VOLUME = "com.radio.xiaomiapp.action.VOLUME"
        const val ACTION_PREPARE_TIMESHIFT = "com.radio.xiaomiapp.action.PREPARE_TIMESHIFT"

        const val EXTRA_STATION_ID = "station_id"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_OUTPUTS = "outputs_spec"
        const val EXTRA_BACKUP_OUTPUTS = "backup_outputs_spec"
        const val EXTRA_VOLUME = "volume"
        const val EXTRA_FROM_SCHEDULE = "from_schedule"
        const val EXTRA_USE_TIMESHIFT = "use_timeshift"
        const val EXTRA_PRELOAD_MINUTES = "preload_minutes"
        const val EXTRA_FADE_IN_SECONDS = "fade_in_seconds"
        const val EXTRA_OUTPUT_ORIGIN = "output_origin"

        fun play(
            context: Context,
            stationId: Long,
            outputs: List<OutputTarget>,
            volume: Int? = null,
            useTimeshift: Boolean = false,
            fadeInSeconds: Int = 0,
            origin: OutputSelectionStore.Origin = OutputSelectionStore.Origin.MANUAL,
            /** 0.4.11 定时任务备用输出：主输出一台都没连上时使用，空表示不启用 */
            backupOutputs: List<OutputTarget> = emptyList()
        ): Boolean {
            val normalized = outputs.distinctBy { it.key() }.take(OutputTarget.MAX_OUTPUTS)
                .ifEmpty { OutputTarget.single(null) }
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PLAY
                putExtra(EXTRA_STATION_ID, stationId)
                putExtra(EXTRA_OUTPUTS, OutputTarget.encode(normalized))
                putExtra(EXTRA_DEVICE_ID, normalized.firstOrNull { it.deviceId != null }?.deviceId ?: -1L)
                putExtra(EXTRA_USE_TIMESHIFT, useTimeshift)
                putExtra(EXTRA_OUTPUT_ORIGIN, origin.name)
                if (volume != null) putExtra(EXTRA_VOLUME, volume)
                if (fadeInSeconds > 0) putExtra(EXTRA_FADE_IN_SECONDS, fadeInSeconds)
                if (backupOutputs.isNotEmpty()) {
                    putExtra(EXTRA_BACKUP_OUTPUTS, OutputTarget.encode(backupOutputs))
                }
            }
            return start(context, intent)
        }

        /** 兼容单设备调用 */
        fun play(
            context: Context,
            stationId: Long,
            deviceId: Long?,
            volume: Int? = null,
            useTimeshift: Boolean = false,
            fadeInSeconds: Int = 0
        ): Boolean = play(
            context,
            stationId,
            OutputTarget.single(deviceId),
            volume,
            useTimeshift,
            fadeInSeconds
        )

        /** 定时预缓冲：提前把流录制到本地，开始时间播放延迟音频 */
        fun prepareTimeshift(
            context: Context,
            stationId: Long,
            deviceId: Long?,
            preloadMinutes: Int
        ): Boolean {
            if (preloadMinutes <= 0) return false
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PREPARE_TIMESHIFT
                putExtra(EXTRA_STATION_ID, stationId)
                putExtra(EXTRA_DEVICE_ID, deviceId ?: -1L)
                putExtra(EXTRA_PRELOAD_MINUTES, preloadMinutes)
            }
            return start(context, intent)
        }

        fun pause(context: Context) = start(context, Intent(context, PlaybackService::class.java).apply { action = ACTION_PAUSE })
        fun resume(context: Context) = start(context, Intent(context, PlaybackService::class.java).apply { action = ACTION_RESUME })
        fun toggle(context: Context) = start(context, Intent(context, PlaybackService::class.java).apply { action = ACTION_TOGGLE })
        fun stop(context: Context) = start(context, Intent(context, PlaybackService::class.java).apply { action = ACTION_STOP })
        fun setVolume(context: Context, volume: Int) = start(
            context,
            Intent(context, PlaybackService::class.java).apply {
                action = ACTION_VOLUME
                putExtra(EXTRA_VOLUME, volume)
            }
        )

        private fun start(context: Context, intent: Intent): Boolean {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.onFailure { AppLog.e(TAG, "启动播放服务失败", it) }
                .getOrDefault(false)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var localPlayer: ExoPlayer? = null
    private val dlnaClients = LinkedHashMap<Long, DlnaClient>()
    private val relay = LocalRelayServer()
    private var playJob: Job? = null
    /** 定时开播音量渐进任务 */
    private var fadeJob: Job? = null
    /** 当前/最近一次渐进的目标音量（暂停时直接落到该音量） */
    private var fadeTargetVolume = 0
    /** 渐进期间上一次向 DLNA 设备下发音量的时刻 */
    private var fadeDlnaPushedAtMs = 0L
    private var sessionId = 0
    private var foregroundStarted = false
    private var mediaSession: MediaSessionCompat? = null
    private var audioFocus: AudioFocusManager? = null
    private var timeshift: TimeshiftRelay? = null
    private var timeshiftStationId: Long = -1L
    private var timeshiftWakeLock: PowerManager.WakeLock? = null
    /** 预缓冲/延迟流期间的 Wi-Fi 高性能锁，避免锁屏后 Wi-Fi 进入省电导致拉流几乎停滞 */
    private var timeshiftWifiLock: WifiManager.WifiLock? = null
    /** 妙播 PCM 推流 sink，停止播放时必须释放搬运线程 */
    private var pcmSink: MiPlayPcmSink? = null
    /** 本次播放的缓冲时长（分钟），来源：定时任务的预缓冲分钟数；手动播放取默认值 */
    @Volatile
    private var bufferMinutes: Int = PlaybackBufferPolicy.DEFAULT_MINUTES
    /** 远端输出（妙播/DLNA）播放期间的 CPU 与 Wi-Fi 锁 */
    private var remoteWakeLock: PowerManager.WakeLock? = null
    private var remoteWifiLock: WifiManager.WifiLock? = null
    /** 播放进度采样：用于识别“位置不前进但状态还是 PLAYING”的隐性卡死 */
    private var lastProgressPosition: Long = -1L
    private var lastProgressAtMs: Long = 0L
    private var stalledSinceMs: Long = 0L
    private var miPlayEngine: MiPlayEngine? = null
    private var localOutputActive = false
    private var activeOutputs: List<OutputTarget> = emptyList()
    /** 当前会话输出的来源：手动选择还是定时任务，卡顿自动恢复沿用同一来源 */
    private var activeOrigin: OutputSelectionStore.Origin = OutputSelectionStore.Origin.MANUAL
    /** 本次播放请求的单调时钟起点，用于统计首音与矩阵建立耗时 */
    private var playbackRequestedAtMs: Long = 0L
    private var stallJob: Job? = null
    private val stallDetector = StallDetector()
    private val stallBudget = StallRecoveryBudget(
        cooldownMs = STALL_COOLDOWN_MS,
        windowMs = STALL_WINDOW_MS,
        maxRecoveries = STALL_MAX_RECOVERIES
    )

    /** 媒体通知的大图：无专辑图时使用应用图标，保证超级岛播放卡片完整 */
    private val defaultArtwork by lazy {
        runCatching { BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher) }.getOrNull()
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        setupMediaSession()
        setupAudioFocus()
        startStallWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val wasIdle = PlayerStateHolder.state.value.status == PlayerStateHolder.Status.IDLE
        if (intent?.action != ACTION_PLAY && !foregroundStarted) {
            // 避免 startForegroundService 后 5 秒未 startForeground 导致 ANR
            ensureForeground(getString(R.string.app_name), "未播放")
        }
        when (intent?.action) {
            ACTION_PLAY -> {
                ensureForeground("正在连接…", "准备播放")
                val stationId = intent.getLongExtra(EXTRA_STATION_ID, -1)
                val legacyDeviceId = intent.getLongExtra(EXTRA_DEVICE_ID, -1).takeIf { it > 0 }
                val outputs = OutputTarget.decode(intent.getStringExtra(EXTRA_OUTPUTS))
                    .ifEmpty { OutputTarget.single(legacyDeviceId) }
                val volume = intent.getIntExtra(EXTRA_VOLUME, -1)
                val useTimeshift = intent.getBooleanExtra(EXTRA_USE_TIMESHIFT, false)
                val fadeInSeconds = intent.getIntExtra(EXTRA_FADE_IN_SECONDS, 0).coerceIn(0, 300)
                val origin = intent.getStringExtra(EXTRA_OUTPUT_ORIGIN)
                    ?.let { runCatching { OutputSelectionStore.Origin.valueOf(it) }.getOrNull() }
                    ?: OutputSelectionStore.Origin.MANUAL
                val backupOutputs = OutputTarget.decode(intent.getStringExtra(EXTRA_BACKUP_OUTPUTS))
                if (volume in 0..100) {
                    PlayerStateHolder.update { it.copy(volume = volume) }
                }
                // 用户主动点播视为新的会话，重置卡顿自动恢复的滚动计数
                resetStallGuard()
                if (stationId > 0) {
                    startPlayback(stationId, outputs, useTimeshift, fadeInSeconds, origin, backupOutputs)
                }
            }
            ACTION_PREPARE_TIMESHIFT -> {
                ensureForeground("预缓冲中…", "正在连接并录制音频流")
                val stationId = intent.getLongExtra(EXTRA_STATION_ID, -1)
                val deviceId = intent.getLongExtra(EXTRA_DEVICE_ID, -1).takeIf { it > 0 }
                val minutes = intent.getIntExtra(EXTRA_PRELOAD_MINUTES, 2)
                if (stationId > 0) startTimeshiftPrepare(stationId, deviceId, minutes)
            }
            ACTION_PAUSE -> pausePlayback()
            ACTION_RESUME -> resumePlayback()
            ACTION_TOGGLE -> togglePlayback()
            ACTION_STOP -> stopPlayback(notify = true)
            ACTION_VOLUME -> {
                val volume = intent.getIntExtra(EXTRA_VOLUME, 50).coerceIn(0, 100)
                applyVolume(volume)
            }
            else -> Unit
        }
        // 空闲状态下的音量/暂停等命令不保留常驻通知
        if (intent?.action != ACTION_PLAY &&
            intent?.action != ACTION_PREPARE_TIMESHIFT &&
            wasIdle &&
            PlayerStateHolder.state.value.status == PlayerStateHolder.Status.IDLE
        ) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        sessionId++
        fadeJob?.cancel()
        fadeJob = null
        stallJob?.cancel()
        stallJob = null
        playJob?.cancel()
        stopTimeshift("服务销毁")
        miPlayEngine?.stop()
        miPlayEngine = null
        releaseLocalPlayer()
        relay.stop()
        releaseDlna()
        audioFocus?.abandon()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        // 服务被系统回收时同步小组件状态，避免桌面一直显示“播放中”
        if (PlayerStateHolder.state.value.status != PlayerStateHolder.Status.IDLE) {
            PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE) }
            com.radio.xiaomiapp.widget.WidgetStateStore.save(this, PlayerStateHolder.state.value)
            RadioWidgetProvider.updateAll(this)
        }
        AppLog.i(TAG, "播放服务销毁")
        super.onDestroy()
    }

    private fun setupMediaSession() {
        val sessionActivity = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_PLAYER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val session = MediaSessionCompat(this, "XiaomiRadio").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onStop() = stopPlayback(notify = true)
            })
            setSessionActivity(sessionActivity)
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            isActive = true
        }
        mediaSession = session
        syncMediaSession()
    }

    private fun setupAudioFocus() {
        audioFocus = AudioFocusManager(
            this,
            onPause = {
                if (PlayerStateHolder.state.value.outputs.any { it.mode != PlayerStateHolder.Mode.LOCAL }) {
                    localPlayer?.pause()
                    miPlayEngine?.pause()
                    dlnaClients.values.forEach { client ->
                        scope.launch(Dispatchers.IO) { runCatching { client.pause() } }
                    }
                    PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PAUSED) }
                    updateNotification(PlayerStateHolder.state.value.stationName, "焦点丢失，已暂停")
                }
            },
            onResume = {
                if (PlayerStateHolder.state.value.outputs.any { it.mode != PlayerStateHolder.Mode.LOCAL }) {
                    localPlayer?.play()
                    miPlayEngine?.resume()
                    dlnaClients.values.forEach { client ->
                        scope.launch(Dispatchers.IO) { runCatching { client.play() } }
                    }
                    PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING) }
                    updateNotification(PlayerStateHolder.state.value.stationName, "焦点恢复，继续播放")
                }
            },
            onDuck = {
                dlnaClients.values.forEach { client ->
                    scope.launch(Dispatchers.IO) { runCatching { client.setVolume(20) } }
                }
            },
            onUnduck = {
                val volume = PlayerStateHolder.state.value.volume
                dlnaClients.values.forEach { client ->
                    scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
                }
            }
        )
    }

    private fun syncMediaSession() {
        val session = mediaSession ?: return
        val state = PlayerStateHolder.state.value
        val playbackState = when (state.status) {
            PlayerStateHolder.Status.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            PlayerStateHolder.Status.BUFFERING,
            PlayerStateHolder.Status.CONNECTING -> PlaybackStateCompat.STATE_BUFFERING
            PlayerStateHolder.Status.PAUSED -> PlaybackStateCompat.STATE_PAUSED
            PlayerStateHolder.Status.ERROR -> PlaybackStateCompat.STATE_ERROR
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(playbackState, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
        )
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(
                    MediaMetadataCompat.METADATA_KEY_TITLE,
                    state.stationName.ifBlank { getString(R.string.app_name) }
                )
                .putString(
                    MediaMetadataCompat.METADATA_KEY_ARTIST,
                    if (state.deviceId > 0) state.deviceName else "手机本地"
                )
                .putString(
                    MediaMetadataCompat.METADATA_KEY_ALBUM,
                    state.stationSubtitle.ifBlank { getString(R.string.app_name) }
                )
                .putString(
                    MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE,
                    state.stationSubtitle
                )
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, defaultArtwork)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, defaultArtwork)
                .build()
        )
    }

    // ============ 播放流程 ============

    /** 定时预缓冲：开始把上游流录制到本地文件，但不播放 */
    private fun startTimeshiftPrepare(stationId: Long, deviceId: Long?, minutes: Int) {
        playJob?.cancel()
        stopEngines()
        stopTimeshift("开始新的预缓冲")
        // 缓冲队列长度以此处设置的预缓冲分钟数为准
        bufferMinutes = PlaybackBufferPolicy.normalizeMinutes(minutes)
        AppLog.i(TAG, "[播放] 缓冲口径：${PlaybackBufferPolicy.summary(bufferMinutes)}")
        playJob = scope.launch {
            try {
                val app = application as RadioApplication
                val station = withContext(Dispatchers.IO) { app.stationRepository.getById(stationId) }
                    ?: run {
                        AppLog.w(TAG, "预缓冲电台不存在 id=$stationId")
                        return@launch
                    }
                val resolved = withContext(Dispatchers.IO) {
                    PlaylistParser.resolvePlayableUrl(station.streamUrl)
                }
                if (resolved.contains(".m3u8", true) ||
                    station.streamFormat.equals("HLS", true) ||
                    station.codec.equals("HLS", true)
                ) {
                    // HLS 是分片清单，不能按字节录制为延迟流，到点直接走实时流
                    AppLog.w(TAG, "HLS 电台不支持预缓冲，将使用实时流：${station.name}")
                    return@launch
                }
                acquireTimeshiftWakeLock()
                val relay = TimeshiftRelay(applicationContext)
                if (relay.start(resolved, station.bitrate, minutes)) {
                    timeshift = relay
                    timeshiftStationId = station.id
                    updateNotification("预缓冲中…", "${station.name} · ${minutes}分钟")
                    AppLog.i(TAG, "任务预缓冲开始 ${station.name}，${minutes} 分钟")
                } else {
                    AppLog.w(TAG, "任务预缓冲启动失败 ${station.name}")
                    releaseTimeshiftWakeLock()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "预缓冲异常", e)
            }
        }
    }

    private fun stopTimeshift(reason: String = "调用方停止") {
        timeshift?.stop(reason)
        timeshift = null
        timeshiftStationId = -1L
        releaseTimeshiftWakeLock()
    }

    /** 预缓冲/延迟播放期间保持 CPU、网络与 Wi-Fi 唤醒，避免锁屏后录制中断 */
    private fun acquireTimeshiftWakeLock() {
        if (timeshiftWakeLock?.isHeld != true) {
            runCatching {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                timeshiftWakeLock = power.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "XiaomiRadio:timeshift"
                ).apply {
                    setReferenceCounted(false)
                    acquire(2 * 60 * 60 * 1000L)
                }
            }.onFailure { AppLog.w(TAG, "预缓冲唤醒锁申请失败: ${it.message}") }
        }
        // 部分机型锁屏后 Wi-Fi 会进入省电模式，长时间拿不到数据；
        // 高性能 Wi-Fi 锁让录制端保持满速，配合 CPU 唤醒锁才能真正录满预缓冲窗口。
        if (timeshiftWifiLock?.isHeld != true) {
            runCatching {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                timeshiftWifiLock = wifi.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "XiaomiRadio:timeshift-wifi"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
                AppLog.i(TAG, "预缓冲 Wi-Fi 高性能锁已获取")
            }.onFailure { AppLog.w(TAG, "预缓冲 Wi-Fi 锁申请失败: ${it.message}") }
        }
    }

    private fun releaseTimeshiftWakeLock() {
        runCatching { timeshiftWakeLock?.takeIf { it.isHeld }?.release() }
        timeshiftWakeLock = null
        runCatching { timeshiftWifiLock?.takeIf { it.isHeld }?.release() }
        timeshiftWifiLock = null
    }

    /** 远端输出播放期间的 CPU + Wi-Fi 锁：锁屏后 Wi-Fi 省电会让妙播/DLNA 断流 */
    private fun acquireRemoteOutputLocks() {
        if (remoteWakeLock?.isHeld != true) {
            runCatching {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                remoteWakeLock = power.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "XiaomiRadio:remote-output"
                ).apply {
                    setReferenceCounted(false)
                    acquire(2 * 60 * 60 * 1000L)
                }
            }.onFailure { AppLog.w(TAG, "远端输出唤醒锁申请失败: ${it.message}") }
        }
        if (remoteWifiLock?.isHeld != true) {
            runCatching {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                remoteWifiLock = wifi.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "XiaomiRadio:remote-output-wifi"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
                AppLog.i(TAG, "[输出] 远端播放 Wi-Fi 高性能锁已获取")
            }.onFailure { AppLog.w(TAG, "远端输出 Wi-Fi 锁申请失败: ${it.message}") }
        }
    }

    private fun releaseRemoteOutputLocks() {
        runCatching { remoteWakeLock?.takeIf { it.isHeld }?.release() }
        remoteWakeLock = null
        runCatching { remoteWifiLock?.takeIf { it.isHeld }?.release() }
        remoteWifiLock = null
    }

    // ============ 卡顿看门狗 ============

    /** 用户主动点播时清空卡顿恢复记录，避免沿用上一轮的次数限制 */
    private fun resetStallGuard() {
        stallDetector.reset()
        stallBudget.reset()
    }

    /** 常驻看门狗：每 5 秒检查一次播放是否停滞，必要时自动重启播放 */
    private fun startStallWatchdog() {
        stallJob?.cancel()
        stallJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(STALL_CHECK_INTERVAL_MS)
                ticks++
                try {
                    checkStall()
                    trackPlaybackProgress()
                    // 每 12 次（约 60 秒）输出一条播放详情，便于离线定位卡顿原因
                    if (ticks % 12 == 0) logPlaybackDetail()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.e(TAG, "卡顿看门狗检查异常", e)
                }
            }
        }
    }

    /**
     * 播放进度采样：识别“状态还是 PLAYING、位置却几乎不前进”的隐性卡死。
     * 常见原因是妙播/DLNA 侧收流变慢把音频线程顶住，此时不会报错也不会进 BUFFERING。
     */
    private fun trackPlaybackProgress() {
        val player = localPlayer
        val state = PlayerStateHolder.state.value
        if (player == null || state.status != PlayerStateHolder.Status.PLAYING) {
            lastProgressPosition = -1L
            stalledSinceMs = 0L
            return
        }
        val position = runCatching { player.currentPosition }.getOrDefault(-1L)
        val now = SystemClock.elapsedRealtime()
        if (lastProgressPosition < 0L) {
            lastProgressPosition = position
            lastProgressAtMs = now
            return
        }
        val wallMs = now - lastProgressAtMs
        if (wallMs < PROGRESS_WINDOW_MS) return
        val advanced = position - lastProgressPosition
        val percent = if (wallMs > 0) advanced * 100 / wallMs else 100
        if (percent < PROGRESS_MIN_PERCENT) {
            if (stalledSinceMs == 0L) stalledSinceMs = now
            AppLog.w(
                TAG,
                "[播放] 进度落后：${wallMs}ms 内位置仅前进 ${advanced}ms（${percent}%），" +
                    "状态=${state.status} 缓冲=${runCatching { player.bufferedPercentage }.getOrDefault(-1)}% " +
                    "妙播Sink=${pcmSink?.statsLine() ?: "无"}"
            )
        } else if (stalledSinceMs != 0L) {
            AppLog.i(
                TAG,
                "[播放] 进度恢复：停滞 ${now - stalledSinceMs}ms 后恢复（本窗口 ${percent}%），" +
                    "妙播Sink=${pcmSink?.statsLine() ?: "无"}"
            )
            stalledSinceMs = 0L
        }
        lastProgressPosition = position
        lastProgressAtMs = now
    }

    /** 定期详情日志：状态、位置、输出数量与预缓冲进度 */
    private fun logPlaybackDetail() {
        val state = PlayerStateHolder.state.value
        if (state.status != PlayerStateHolder.Status.PLAYING &&
            state.status != PlayerStateHolder.Status.BUFFERING
        ) {
            return
        }
        val position = localPlayer?.let { runCatching { it.currentPosition }.getOrDefault(-1L) } ?: -1L
        val relay = timeshift
        AppLog.i(
            TAG,
            "播放详情：状态=${state.status} 位置=$position 输出数=${state.outputs.size} " +
                "预缓冲已录=${relay?.bufferedBytes() ?: 0} 字节 延迟≈${relay?.delaySeconds() ?: 0} 秒" +
                " 预缓冲电台=$timeshiftStationId"
        )
        AudioDiagnostics.log(this, TAG, localPlayer, "定期检查")
    }

    private fun checkStall() {
        val player = localPlayer
        if (player == null) {
            stallDetector.reset()
            return
        }
        val state = PlayerStateHolder.state.value
        val now = SystemClock.elapsedRealtime()
        val position = runCatching { player.currentPosition }.getOrDefault(-1L)
        if (!stallDetector.shouldRecover(now, state.status, position)) return
        if (state.stationId <= 0) {
            stallDetector.reset()
            return
        }
        when (stallBudget.decide(now)) {
            StallRecoveryBudget.Decision.COOLDOWN -> {
                stallDetector.reset()
                return
            }
            StallRecoveryBudget.Decision.EXHAUSTED -> {
                AppLog.w(TAG, "15 分钟内已自动恢复 ${stallBudget.used} 次，停止自动重试")
                stallDetector.reset()
                sessionId++
                playJob?.cancel()
                stopEngines()
                PlayerStateHolder.update {
                    it.copy(
                        status = PlayerStateHolder.Status.ERROR,
                        error = "网络不稳定，播放多次中断，请手动重试"
                    )
                }
                updateNotification(state.stationName, "网络不稳定，请手动重试")
                syncMediaSession()
                PlaybackSessionStore.save(this, PlayerStateHolder.state.value)
                RadioWidgetProvider.updateAll(this)
                return
            }
            StallRecoveryBudget.Decision.ALLOW -> Unit
        }
        AppLog.w(
            TAG,
            "检测到播放卡顿（状态=${state.status}，位置=$position），自动重启播放" +
                "（第 ${stallBudget.used} 次，实时流）"
        )
        stallDetector.reset()
        startPlayback(state.stationId, activeOutputs.ifEmpty { targetsFromState(state) })
    }

    private fun startPlayback(
        stationId: Long,
        requestedOutputs: List<OutputTarget>,
        useTimeshift: Boolean = false,
        fadeInSeconds: Int = 0,
        origin: OutputSelectionStore.Origin = activeOrigin,
        /** 0.4.11 定时任务备用输出；非定时触发时为空列表 */
        backupOutputs: List<OutputTarget> = emptyList(),
        /** 已切换过一次备用：为 true 时不再切换，杜绝主→备→主死循环 */
        fallbackAttempted: Boolean = false
    ) {
        // 新会话先取消旧的渐进任务，避免上一轮渐进继续改音量
        fadeJob?.cancel()
        fadeJob = null
        playJob?.cancel()
        sessionId++
        activeOrigin = origin
        val currentSession = sessionId
        playbackRequestedAtMs = SystemClock.elapsedRealtime()
        // EXTRA_VOLUME 已在 onStartCommand 写入，这里即为本次任务的目标音量
        val targetVolume = PlayerStateHolder.state.value.volume
        val initialVolume = if (fadeInSeconds > 0) 0 else targetVolume
        if (fadeInSeconds > 0) {
            // 渐进从静音起步：先把状态音量置 0，避免播放器/远端设备按上次音量突然出声
            PlayerStateHolder.update { it.copy(volume = 0) }
        }
        val relayState = timeshift
        val relaySameStation = relayState != null && timeshiftStationId == stationId
        val bufferedSeconds = if (relaySameStation) relayState!!.bufferedSeconds() else 0L
        // 预缓冲被系统冻结时可能只录到几十秒数据，延迟流会立刻放空并卡在缓冲中。
        // 要求至少达到任务预缓冲目标的一半（10 分钟任务需 300 秒），
        // 只有几十秒/一两百秒时宁可走实时流，避免开播两三分钟后又断。
        val relayTargetSeconds = if (relaySameStation) relayState!!.targetSeconds() else 0L
        val requiredSeconds = TimeshiftAdequacy.requiredSeconds(relayTargetSeconds, MIN_TIMESHIFT_SECONDS)
        val bufferEnough = TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds, requiredSeconds)
        val canUseTimeshift = useTimeshift && relayState != null && relayState.isReady &&
            relaySameStation && bufferEnough
        if (useTimeshift && relaySameStation && !bufferEnough) {
            AppLog.w(
                TAG,
                "预缓冲数据不足（已录 ${relayState?.bufferedBytes() ?: 0} 字节≈$bufferedSeconds 秒，" +
                    "目标 $relayTargetSeconds 秒，要求至少 $requiredSeconds 秒），改用实时流"
            )
        }
        if (!canUseTimeshift) {
            if (useTimeshift && !relaySameStation) {
                AppLog.w(
                    TAG,
                    "预缓冲不可用（已录制 ${relayState?.bufferedBytes() ?: 0} 字节，" +
                        "relay=${relayState != null}，预缓冲电台=$timeshiftStationId，" +
                        "当前电台=$stationId），回退实时流"
                )
            }
            stopTimeshift("开播时预缓冲不可用，回退实时流")
        }
        if (!canUseTimeshift) {
            // 没有可用的预缓冲延迟流（手动播放 / 预缓冲关闭 / 数据不足）时，
            // 缓冲口径回到默认分钟数，且不会额外等待，起播仍是立刻出声
            bufferMinutes = PlaybackBufferPolicy.DEFAULT_MINUTES
        }

        // 每次真正起播都把本次输出写回现场选择：
        // 手动播放写入用户选择，定时任务写入任务配置，播放页/输出页此后读取同一份数据
        val matrixEnabled = PlaybackSettings.isMatrixEnabled(this)
        val allTargets = OutputSelectionStore.set(this, requestedOutputs, origin)
        val targets = OutputSelectionRules.effectiveTargets(allTargets, matrixEnabled)
        val singleMode = !matrixEnabled
        if (singleMode) {
            // 单设备模式把现场选择一并收敛，避免页面显示 4 台却只播 1 台
            if (allTargets.size > targets.size) {
                OutputSelectionStore.set(this, targets, origin)
            }
            AppLog.i(
                TAG,
                "单设备直出模式（矩阵已关闭）：使用 " +
                    targets.joinToString { "${it.deviceId ?: "本地"}:${it.channels.id}" } +
                    "，忽略其余 ${(allTargets.size - targets.size).coerceAtLeast(0)} 个输出"
            )
        }

        playJob = scope.launch {
            try {
                stopEngines()
                activeOutputs = targets
                // 起播前先记录系统侧音量与路由，便于区分“没解出音频”和“音量/路由不对”
                AudioDiagnostics.log(this@PlaybackService, TAG, null, "播放请求")
                PlayerStateHolder.update {
                    it.copy(
                        stationId = stationId,
                        status = PlayerStateHolder.Status.CONNECTING,
                        error = null
                    )
                }
                updateNotification("正在连接…", "")

                val app = application as RadioApplication
                val (station, deviceMap) = withContext(Dispatchers.IO) {
                    val station = app.stationRepository.getById(stationId)
                    val devices = targets.mapNotNull { it.deviceId }
                        .distinct()
                        .mapNotNull { id -> app.speakerRepository.getById(id)?.let { id to it } }
                        .toMap()
                    station to devices
                }
                if (station == null) {
                    fail("电台不存在，可能已被删除")
                    return@launch
                }
                if (currentSession != sessionId) return@launch

                AppLog.i(
                    TAG,
                    "[播放] 请求 电台=${station.name} " +
                        "输出=${targets.joinToString { "${it.deviceId ?: "本地"}:${it.channels.id}" }}" +
                        " 来源=${origin.name} 矩阵=${if (singleMode) "关(单设备)" else "开"}" +
                        " 音量=$targetVolume 渐进=${fadeInSeconds}s" +
                        " 预缓冲=" + when {
                            canUseTimeshift -> "延迟流(已录${bufferedSeconds}s/目标${relayTargetSeconds}s/要求${requiredSeconds}s)"
                            useTimeshift -> "不足回退实时流(已录${bufferedSeconds}s/要求${requiredSeconds}s)"
                            else -> "未使用"
                        } +
                        " 缓冲口径=" + PlaybackBufferPolicy.summary(bufferMinutes) +
                        " 环境=${DeviceDiagnostics.snapshot(this@PlaybackService)}"
                )
                PlayerStateHolder.update {
                    it.copy(
                        stationId = station.id,
                        stationName = station.name,
                        stationSubtitle = buildSubtitle(station),
                        error = null
                    )
                }
                updateNotification(station.name, "正在缓冲…")

                val timeshiftUrl = if (canUseTimeshift) relayState?.streamUrl() else null
                if (canUseTimeshift && timeshiftUrl == null) {
                    AppLog.w(TAG, "[播放] 预缓冲地址不可用，回退实时流")
                    stopTimeshift("预缓冲地址不可用")
                }
                val resolvedUrl = timeshiftUrl ?: withContext(Dispatchers.IO) {
                    PlaylistParser.resolvePlayableUrl(station.streamUrl)
                }
                if (currentSession != sessionId) return@launch
                if (timeshiftUrl != null) {
                    AppLog.i(
                        TAG,
                        "[播放] 使用预缓冲延迟流 ${station.name}（已录 ${relayState?.bufferedBytes() ?: 0} 字节，" +
                            "延迟约 ${relayState?.delaySeconds() ?: 0} 秒）统计：${relayState?.summary()}"
                    )
                }

                val volume = initialVolume
                val started = mutableListOf<PlayerStateHolder.OutputState>()
                val errors = mutableListOf<String>()

                val localTarget = targets.firstOrNull { it.deviceId == null }
                val miPlayOutputs = targets.mapNotNull { target ->
                    val device = target.deviceId?.let { deviceMap[it] } ?: return@mapNotNull null
                    if (device.supportsMiPlay) device to target.channels else null
                }
                val dlnaOutputs = targets.mapNotNull { target ->
                    val device = target.deviceId?.let { deviceMap[it] } ?: return@mapNotNull null
                    if (!device.supportsMiPlay && device.canCast) device to target.channels else null
                }
                targets.mapNotNull { target ->
                    val device = target.deviceId?.let { deviceMap[it] } ?: return@mapNotNull null
                    if (!device.supportsMiPlay && !device.canCast) device else null
                }.forEach { errors += "${it.name} 缺少可用的投放方式" }

                // DLNA：多个音箱同时拉取本机中继
                if (dlnaOutputs.isNotEmpty()) {
                    if (resolvedUrl.contains(".m3u8", true)) {
                        errors += "HLS 流不支持 DLNA 输出"
                    } else if (!relay.start()) {
                        errors += "无法启动本机音频中继"
                    } else {
                        val localUrl = relay.localStreamUrl(resolvedUrl)
                        if (localUrl == null) {
                            errors += "无法获取本机局域网地址"
                        } else {
                            audioFocus?.request()
                            dlnaOutputs.forEach { (device, _) ->
                                val dlnaStartMs = SystemClock.elapsedRealtime()
                                AppLog.i(TAG, "[输出] DLNA 连接开始：${device.name}（控制地址=${device.dlnaControlUrl}）")
                                if (startDlnaOutput(device, localUrl, volume)) {
                                    AppLog.i(
                                        TAG,
                                        "[输出] DLNA 就绪：${device.name} " +
                                            "耗时=${SystemClock.elapsedRealtime() - dlnaStartMs}ms 地址=$localUrl"
                                    )
                                    started += PlayerStateHolder.OutputState(
                                        device.id,
                                        device.name,
                                        PlayerStateHolder.Mode.SPEAKER,
                                        ChannelMode.STEREO
                                    )
                                } else {
                                    AppLog.w(
                                        TAG,
                                        "[输出] DLNA 失败：${device.name} " +
                                            "耗时=${SystemClock.elapsedRealtime() - dlnaStartMs}ms"
                                    )
                                    errors += "${device.name} 连接失败"
                                    releaseDlna(device.id)
                                }
                            }
                        }
                    }
                }

                // 本地与妙播共用一次解码；妙播静音分流，本地按声道输出
                var appDecodeStarted = false
                if (localTarget != null || miPlayOutputs.isNotEmpty()) {
                    val sink = if (miPlayOutputs.isNotEmpty()) {
                        MiPlayPcmSink(PlaybackBufferPolicy.queueCapacityBytes(bufferMinutes))
                    } else null
                    pcmSink = sink
                    val player = createAppPlayer(
                        station = station,
                        url = resolvedUrl,
                        currentSession = currentSession,
                        sink = sink,
                        localChannels = localTarget?.channels,
                        localSelected = localTarget != null,
                        localRoute = localTarget?.localRoute ?: LocalRoute.SPEAKER,
                        volume = volume,
                        timeshiftStream = timeshiftUrl != null
                    )
                    localPlayer = player
                    localOutputActive = localTarget != null
                    appDecodeStarted = true
                    if (localTarget != null) {
                        started += PlayerStateHolder.OutputState(
                            -1L,
                            localTarget.localRoute.label,
                            PlayerStateHolder.Mode.LOCAL,
                            localTarget.channels,
                            localTarget.localRoute
                        )
                    }
                    if (miPlayOutputs.isNotEmpty()) {
                        // 妙播矩阵建链易受瞬时故障影响（Broken pipe、RTSP 握手中断等），最多尝试 3 次；
                        // 单设备模式下只试 1 次，快速失败并回退手机扬声器
                        val castDeviceNames = miPlayOutputs.joinToString("、") { it.first.name }
                        val maxAttempts = if (singleMode) 1 else MiPlayRetryPolicy.MAX_ATTEMPTS
                        var attempt = 1
                        var castSucceeded = false
                        var lastMessage = "未知错误"
                        while (attempt <= maxAttempts && !castSucceeded) {
                            val waitMs = MiPlayRetryPolicy.delayBeforeAttemptMs(attempt)
                            if (waitMs > 0) delay(waitMs)
                            if (currentSession != sessionId) {
                                miPlayEngine?.stop()
                                miPlayEngine = null
                                return@launch
                            }
                            AppLog.i(
                                TAG,
                                "妙播矩阵连接开始：第 $attempt/$maxAttempts 次，" +
                                    "设备=$castDeviceNames（共 ${miPlayOutputs.size} 台）"
                            )
                            val engine = MiPlayEngine(this@PlaybackService)
                            miPlayEngine = engine
                            val castStartMs = SystemClock.elapsedRealtime()
                            val castResult = withContext(Dispatchers.IO) {
                                engine.start(
                                    miPlayOutputs.map { (device, channels) ->
                                        device.toCastDevice() to channels.toRoute()
                                    }
                                ) { status -> updateNotification(station.name, "妙播：$status") }
                            }
                            if (currentSession != sessionId) {
                                engine.stop()
                                miPlayEngine = null
                                return@launch
                            }
                            val elapsedMs = SystemClock.elapsedRealtime() - castStartMs
                            if (castResult.isSuccess) {
                                AppLog.i(
                                    TAG,
                                    "妙播矩阵连接成功：第 $attempt 次，耗时=${elapsedMs}ms，" +
                                        "设备=$castDeviceNames"
                                )
                                miPlayOutputs.forEach { (device, channels) ->
                                    started += PlayerStateHolder.OutputState(
                                        device.id,
                                        device.name,
                                        PlayerStateHolder.Mode.MIPLAY,
                                        channels
                                    )
                                }
                                castSucceeded = true
                            } else {
                                lastMessage = castResult.exceptionOrNull()?.message ?: "未知错误"
                                AppLog.w(
                                    TAG,
                                    "妙播矩阵第 $attempt 次失败：$lastMessage" +
                                        "（耗时=${elapsedMs}ms，设备数=${miPlayOutputs.size}）"
                                )
                                engine.stop()
                                miPlayEngine = null
                                if (MiPlayRetryPolicy.shouldRetry(attempt) && attempt < maxAttempts) {
                                    AppLog.i(
                                        TAG,
                                        "将在 ${MiPlayRetryPolicy.delayBeforeAttemptMs(attempt + 1)}ms 后重试妙播连接"
                                    )
                                }
                                attempt++
                            }
                        }
                        if (!castSucceeded) {
                            // 妙播失败只屏蔽这些设备，不回退手机扬声器；
                            // 同时选中的本机/DLNA 输出继续播放
                            val failedNames = miPlayOutputs.joinToString("、") { it.first.name }
                            errors += "小米妙播连接失败：$failedNames"
                            AppLog.w(TAG, "已屏蔽妙播设备：$failedNames（$lastMessage）")
                        }
                    }
                }

                // 0.4.11：主输出一台都没连上才切备用；部分成功保持现状，不打断已建立的输出。
                // 这里只记日志/准备切换，不写 ERROR，用户看到的仍是“正在连接…”。
                if (ScheduleBackupPolicy.shouldSwitch(started.size, fallbackAttempted)) {
                    val usableBackup = ScheduleBackupPolicy.selectBackup(
                        backup = backupOutputs,
                        attempted = targets,
                        knownDeviceIds = deviceMap.keys
                    )
                    val detail = errors.joinToString("；").ifBlank { "连接失败" }
                    if (usableBackup.isNotEmpty()) {
                        AppLog.w(
                            TAG,
                            "[播放] 主输出全部失败（$detail），切换到备用输出 " +
                                "${OutputTarget.encode(usableBackup)}（本次会话只切换一次）"
                        )
                        val switchSession = currentSession
                        stopEngines()
                        scope.launch {
                            delay(BACKUP_SWITCH_DELAY_MS)
                            if (switchSession != sessionId) {
                                // 停止闹钟/用户切台已经接管，不能再被备用输出拉起
                                AppLog.i(TAG, "[播放] 切换备用输出前会话已变更（停止/切台），放弃切换")
                                return@launch
                            }
                            startPlayback(
                                stationId = stationId,
                                requestedOutputs = usableBackup,
                                // 复用已录好的延迟流，不重连上游（数据不足时 startPlayback 自己退回实时流）
                                useTimeshift = useTimeshift,
                                fadeInSeconds = fadeInSeconds,
                                origin = origin,
                                backupOutputs = emptyList(),
                                fallbackAttempted = true
                            )
                        }
                        return@launch
                    }
                    if (backupOutputs.isNotEmpty()) {
                        AppLog.w(
                            TAG,
                            "[播放] 备用输出不可用（与主输出重复或设备已删除），跳过切换；主输出失败原因=$detail"
                        )
                    }
                }

                if (started.isEmpty() && singleMode && localTarget == null) {
                    // 单设备模式优先保证“能出声”：远端设备失败直接回退本机扬声器
                    val detail = errors.joinToString("；").ifBlank { "连接失败" }
                    AppLog.w(TAG, "单设备模式：输出连接失败（$detail），自动回退手机扬声器")
                    val switchSession = currentSession
                    stopEngines()
                    scope.launch {
                        delay(BACKUP_SWITCH_DELAY_MS)
                        if (switchSession != sessionId) return@launch
                        startPlayback(
                            stationId = stationId,
                            requestedOutputs = OutputTarget.single(null),
                            // 保留已录好的预缓冲：数据不足时 startPlayback 会自己回退实时流
                            useTimeshift = useTimeshift,
                            backupOutputs = emptyList(),
                            fallbackAttempted = true
                        )
                    }
                    return@launch
                }

                if (started.isEmpty()) {
                    // 全部输出均失败：屏蔽所有输出并置 ERROR，绝不回退手机扬声器
                    val detail = errors.joinToString("；").ifBlank { "所有输出连接失败" }
                    AppLog.w(TAG, "所有输出设备均失败，已屏蔽全部输出且不回退手机扬声器：$detail")
                    stopEngines()
                    // stopEngines 会清空 activeOutputs，这里恢复用户所选输出，
                    // 保证「播放」重试仍按原设备尝试，而不是隐式转向手机扬声器
                    activeOutputs = targets
                    // 保留本次尝试的输出列表，供播放页/通知重试时继续按原设备拉起
                    val attempted = targets.map { target ->
                        val device = target.deviceId?.let { deviceMap[it] }
                        when {
                            target.deviceId == null -> PlayerStateHolder.OutputState(
                                -1L,
                                target.localRoute.label,
                                PlayerStateHolder.Mode.LOCAL,
                                target.channels,
                                target.localRoute
                            )
                            device != null -> PlayerStateHolder.OutputState(
                                device.id,
                                device.name,
                                if (device.supportsMiPlay) PlayerStateHolder.Mode.MIPLAY
                                else PlayerStateHolder.Mode.SPEAKER,
                                target.channels
                            )
                            else -> PlayerStateHolder.OutputState(
                                target.deviceId,
                                "设备#${target.deviceId}",
                                PlayerStateHolder.Mode.SPEAKER,
                                target.channels
                            )
                        }
                    }
                    val attemptedModes = attempted.map { it.mode }.distinct()
                    PlayerStateHolder.update {
                        it.copy(
                            stationId = station.id,
                            stationName = station.name,
                            deviceId = attempted.firstOrNull { out -> out.deviceId > 0 }?.deviceId ?: -1L,
                            deviceName = attempted.joinToString(" + ") { out -> out.deviceName },
                            mode = if (attemptedModes.size == 1) attemptedModes.first()
                            else PlayerStateHolder.Mode.MULTI,
                            outputs = attempted,
                            status = PlayerStateHolder.Status.ERROR,
                            error = if (fallbackAttempted) {
                                "输出设备不可用（主输出与备用输出均失败）：$detail"
                            } else {
                                "输出设备不可用：$detail"
                            }
                        )
                    }
                    updateNotification(station.name, "输出设备不可用")
                    syncMediaSession()
                    PlaybackSessionStore.save(this@PlaybackService, PlayerStateHolder.state.value)
                    RadioWidgetProvider.updateAll(this@PlaybackService)
                    return@launch
                } else {
                    val modes = started.map { it.mode }.distinct()
                    val mode = if (modes.size == 1) modes.first() else PlayerStateHolder.Mode.MULTI
                    val names = started.joinToString(" + ") { it.deviceName }
                    val firstRemote = started.firstOrNull { it.deviceId > 0 }?.deviceId ?: -1L
                    PlayerStateHolder.update {
                        it.copy(
                            deviceId = firstRemote,
                            deviceName = names.ifBlank { "手机本地" },
                            mode = mode,
                            outputs = started,
                            status = PlaybackStatusResolver.resolve(
                                appDecodeStarted,
                                localPlayer?.playbackState == Player.STATE_READY
                            ),
                            error = errors.takeIf { list -> list.isNotEmpty() }?.joinToString("；")
                        )
                    }
                    updateNotification(station.name, names.ifBlank { "手机本地" })
                    // 远端输出（妙播/DLNA）在锁屏后最容易因 Wi-Fi 省电而断流，
                    // 播放期间同样持有 CPU/Wi-Fi 锁，避免“解锁才恢复”
                    if (started.any { it.deviceId > 0 }) acquireRemoteOutputLocks()
                    AppLog.i(
                        TAG,
                        "矩阵播放已建立：$names" +
                            "（耗时=${SystemClock.elapsedRealtime() - playbackRequestedAtMs}ms）"
                    )
                    if (errors.isNotEmpty()) {
                        AppLog.w(TAG, "已屏蔽设备/原因：${errors.joinToString("；")}")
                    }
                    // 输出建立成功后才开始渐进；全部失败/提前返回的路径不启动
                    if (fadeInSeconds > 0 && currentSession == sessionId) {
                        startVolumeFade(targetVolume, fadeInSeconds, currentSession)
                    }
                }
                withContext(Dispatchers.IO) { app.stationRepository.markPlayed(station.id) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "播放流程异常", e)
                fail(e.message ?: "播放失败")
            }
        }
    }

    private fun createAppPlayer(
        station: RadioStation,
        url: String,
        currentSession: Int,
        sink: MiPlayPcmSink?,
        localChannels: ChannelMode?,
        localSelected: Boolean,
        localRoute: LocalRoute,
        volume: Int,
        timeshiftStream: Boolean = false
    ): ExoPlayer {
        applyLocalRoute(localRoute)
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(
            this,
            MiPlayRenderersFactory(this, sink, localChannels)
        )
            .setAudioAttributes(attributes, true)
            // 缓冲口径 = 预缓冲时长 N 分钟：上限 N 分钟、下限 15 秒保底；
            // 起播仍只等 2 秒、重缓冲 3 秒，保证手动播放立刻出声
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        PlaybackBufferPolicy.minBufferMs(bufferMinutes),
                        PlaybackBufferPolicy.maxBufferMs(bufferMinutes),
                        PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS,
                        PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                    )
                    .build()
            )
            .build()
        // 后台/锁屏播放期间持有网络唤醒锁，避免 CPU 休眠导致缓冲停滞
        player.setWakeMode(C.WAKE_MODE_NETWORK)
        // 仅在状态真正变化时输出调试日志，避免看门狗轮询导致刷屏
        var lastLoggedState = -1
        // 首次进入 READY（首音可播）时输出一次耗时，便于分析定时播放延迟
        var firstReadyLogged = false
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (currentSession != sessionId) return
                if (playbackState != lastLoggedState) {
                    lastLoggedState = playbackState
                    AppLog.d(TAG, "播放状态=${playbackStateName(playbackState)} 预缓冲流=$timeshiftStream")
                }
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.BUFFERING) }
                    }
                    Player.STATE_READY -> {
                        if (!firstReadyLogged) {
                            firstReadyLogged = true
                            AppLog.i(
                                TAG,
                                "首音就绪：距播放请求 " +
                                    "${SystemClock.elapsedRealtime() - playbackRequestedAtMs}ms" +
                                    "（预缓冲流=$timeshiftStream）"
                            )
                            // 首音就绪时把音量、路由、轨道一次性落盘，便于判断“状态在播但没声音”
                            AudioDiagnostics.log(this@PlaybackService, TAG, player, "首音就绪")
                        }
                        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING) }
                        updateNotification(station.name, "播放中")
                    }
                    Player.STATE_ENDED -> {
                        if (timeshiftStream) {
                            // 延迟流被服务端结束（缓冲耗尽），无缝切回实时流，不置 IDLE
                            AppLog.w(
                                TAG,
                                "[播放] 延迟流结束（服务端关闭），切实时流；" +
                                    "本段时长=${SystemClock.elapsedRealtime() - playbackRequestedAtMs}ms " +
                                    "预缓冲=${timeshift?.summary() ?: "已释放"}"
                            )
                            startPlayback(
                                station.id,
                                activeOutputs.ifEmpty { targetsFromState(PlayerStateHolder.state.value) },
                                useTimeshift = false
                            )
                            return
                        }
                        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE) }
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (currentSession != sessionId) return
                // 轨道列表能直接回答“到底有没有解出音频轨”
                AudioDiagnostics.log(this@PlaybackService, TAG, player, "轨道变化")
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AppLog.i(TAG, "音频会话建立：sessionId=$audioSessionId")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (currentSession != sessionId) return
                AppLog.i(TAG, "isPlaying=$isPlaying 预缓冲流=$timeshiftStream")
            }

            override fun onPlayerError(error: PlaybackException) {                if (currentSession != sessionId) return
                if (timeshiftStream) {
                    // 延迟流出错同样切回实时流，避免停在 ERROR
                    AppLog.w(
                        TAG,
                        "[播放] 延迟流出错（${error.errorCodeName}），切换实时流；" +
                            "本段时长=${SystemClock.elapsedRealtime() - playbackRequestedAtMs}ms " +
                            "预缓冲=${timeshift?.summary() ?: "已释放"}"
                    )
                    startPlayback(
                        station.id,
                        activeOutputs.ifEmpty { targetsFromState(PlayerStateHolder.state.value) },
                        useTimeshift = false
                    )
                    return
                }
                AppLog.e(TAG, "解码播放错误: ${error.errorCodeName}", error)
                PlayerStateHolder.update {
                    it.copy(status = PlayerStateHolder.Status.ERROR, error = friendlyError(error))
                }
                updateNotification(station.name, "播放失败")
            }
        })
        // 只有选中手机本地时才出声；纯妙播输出保持静音
        player.volume = if (localSelected) volume / 100f else 0f
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
        AppLog.i(
            TAG,
            "本地播放器已启动：音量=${if (localSelected) volume else 0} 声道=${localChannels?.id ?: "无"}" +
                " 路由=${localRoute.label} 地址=$url"
        )
        AudioDiagnostics.log(this, TAG, player, "播放器创建")
        return player
    }

    private suspend fun startDlnaOutput(
        device: SpeakerDevice,
        localUrl: String,
        volume: Int
    ): Boolean {
        val controlUrl = device.dlnaControlUrl ?: return false
        val client = DlnaClient(controlUrl, device.dlnaRenderingControlUrl)
        dlnaClients[device.id] = client
        val setUri = client.setAvTransportUri(localUrl)
        if (setUri.isFailure) {
            AppLog.w(
                TAG,
                "[输出] ${device.name} 不接受该音频流：${setUri.exceptionOrNull()?.message}" +
                    "（控制地址=$controlUrl）"
            )
            return false
        }
        val play = client.play()
        if (play.isFailure) {
            AppLog.w(
                TAG,
                "[输出] ${device.name} 播放指令失败：${play.exceptionOrNull()?.message}"
            )
            return false
        }
        client.setVolume(volume)
        AppLog.i(TAG, "[输出] DLNA 播放已下发：${device.name} 音量=$volume")
        launchStatusPolling(device.id, client, device.name)
        return true
    }

    private fun SpeakerDevice.toCastDevice() = com.radio.xiaomiapp.casting.CastDevice(
        id = "miplay:$ipAddress",
        name = name,
        protocol = com.radio.xiaomiapp.casting.CastProtocol.MIPLAY,
        host = ipAddress,
        canPlay = true
    )

    private fun ChannelMode.toRoute(): AudioChannelRoute = when (this) {
        ChannelMode.LEFT -> AudioChannelRoute.LeftAsMono
        ChannelMode.RIGHT -> AudioChannelRoute.RightAsMono
        else -> AudioChannelRoute.Stereo
    }

    private fun launchStatusPolling(deviceId: Long, client: DlnaClient, deviceName: String) {
        val mySession = sessionId
        scope.launch {
            repeat(3) { index ->
                kotlinx.coroutines.delay(if (index == 0) 5000 else 15000)
                if (mySession != sessionId || dlnaClients[deviceId] !== client) return@launch
                val transport = client.getTransportState().getOrNull()
                AppLog.d(TAG, "DLNA 状态（$deviceName）=$transport")
                if (transport == null) {
                    if (index == 0) {
                        PlayerStateHolder.update {
                            it.copy(error = "无法读取 ${deviceName} 播放状态，请确认音箱已开启 DLNA")
                        }
                    }
                } else if (transport.contains("STOPPED") &&
                    PlayerStateHolder.state.value.status == PlayerStateHolder.Status.PLAYING
                ) {
                    PlayerStateHolder.update { it.copy(error = "${deviceName} 已停止播放") }
                    return@launch
                }
            }
        }
    }

    private fun pausePlayback() {
        val state = PlayerStateHolder.state.value
        if (state.status != PlayerStateHolder.Status.PLAYING && state.status != PlayerStateHolder.Status.BUFFERING) return
        // 暂停即结束渐进，并直接落到目标音量（避免恢复播放时仍是半程音量）
        val fading = fadeJob != null
        val fadeTarget = fadeTargetVolume
        fadeJob?.cancel()
        fadeJob = null
        localPlayer?.pause()
        miPlayEngine?.pause()
        dlnaClients.values.forEach { client ->
            scope.launch(Dispatchers.IO) { runCatching { client.pause() } }
        }
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PAUSED) }
        if (fading) applyVolume(fadeTarget)
        updateNotification(state.stationName, "已暂停")
    }

    private fun resumePlayback() {
        val state = PlayerStateHolder.state.value
        val hasLocal = localPlayer != null
        val hasMiPlay = miPlayEngine != null
        val hasDlna = dlnaClients.isNotEmpty()
        if (!hasLocal && !hasMiPlay && !hasDlna) {
            // 引擎已被释放（如进程重建/播放结束），按原输出重新拉流；
            // 若定时预缓冲仍在录制同一电台，优先复用延迟流
            if (state.stationId > 0) {
                resetStallGuard()
                val relayReady = timeshift?.isReady == true && timeshiftStationId == state.stationId
                startPlayback(state.stationId, targetsFromState(state), useTimeshift = relayReady)
            }
            return
        }
        localPlayer?.play()
        miPlayEngine?.resume()
        dlnaClients.values.forEach { client ->
            scope.launch(Dispatchers.IO) { runCatching { client.play() } }
        }
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING, error = null) }
        updateNotification(state.stationName, "播放中")
    }

    private fun targetsFromState(state: PlayerStateHolder.State): List<OutputTarget> =
        state.outputs
            .map { OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute) }
            .ifEmpty { OutputTarget.single(state.deviceId.takeIf { it > 0 }) }

    /** 手机本机音频路由：扬声器 / 听筒 / 蓝牙（系统已连接设备） */
    @Suppress("DEPRECATION")
    private fun applyLocalRoute(route: LocalRoute) {
        runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            when (route) {
                LocalRoute.SPEAKER -> {
                    audio.mode = AudioManager.MODE_NORMAL
                    audio.isSpeakerphoneOn = true
                }
                LocalRoute.EARPIECE -> {
                    audio.mode = AudioManager.MODE_IN_COMMUNICATION
                    audio.isSpeakerphoneOn = false
                }
                LocalRoute.BLUETOOTH -> {
                    audio.mode = AudioManager.MODE_NORMAL
                    audio.isSpeakerphoneOn = false
                }
            }
        }.onFailure { AppLog.w(TAG, "设置本机音频路由失败：${it.message}") }
    }

    @Suppress("DEPRECATION")
    private fun resetLocalRoute() {
        runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.mode = AudioManager.MODE_NORMAL
            audio.isSpeakerphoneOn = false
        }
    }

    private fun togglePlayback() {
        when (PlayerStateHolder.state.value.status) {
            PlayerStateHolder.Status.PLAYING, PlayerStateHolder.Status.BUFFERING -> pausePlayback()
            PlayerStateHolder.Status.PAUSED -> resumePlayback()
            else -> {
                val state = PlayerStateHolder.state.value
                if (state.status == PlayerStateHolder.Status.ERROR && state.stationId > 0) {
                    // 出错后按播放键表示重试，而不是关闭服务
                    resetStallGuard()
                    startPlayback(state.stationId, activeOutputs.ifEmpty { targetsFromState(state) })
                } else {
                    stopPlayback(notify = true)
                }
            }
        }
    }

    /**
     * 音量渐进：从 0 线性升到目标音量，步进 [VolumeFade.STEP_MS]。
     * 暂停/停止/切台/手动调音量都会取消 fadeJob。
     */
    private fun startVolumeFade(target: Int, seconds: Int, currentSession: Int) {
        fadeJob?.cancel()
        val safeTarget = target.coerceIn(0, 100)
        val durationMs = seconds.toLong() * 1000L
        fadeTargetVolume = safeTarget
        fadeDlnaPushedAtMs = 0L
        if (durationMs <= 0L || safeTarget <= 0) {
            fadeJob = null
            applyVolume(safeTarget)
            return
        }
        val startedAtMs = SystemClock.elapsedRealtime()
        // 懒启动：先完成 fadeJob 赋值，避免协程体内清空自己后又被外层赋值覆盖
        val job = scope.launch(start = CoroutineStart.LAZY) {
            while (isActive && currentSession == sessionId) {
                val elapsedMs = SystemClock.elapsedRealtime() - startedAtMs
                val volume = VolumeFade.volumeAt(safeTarget, elapsedMs, durationMs)
                applyVolumeQuiet(volume)
                if (volume >= safeTarget) break
                delay(VolumeFade.STEP_MS)
            }
            if (!isActive || currentSession != sessionId) return@launch
            fadeJob = null
            applyVolume(safeTarget)
            AppLog.i(TAG, "音量渐进完成：目标 $target%，用时 ${seconds}s")
        }
        fadeJob = job
        job.start()
    }

    /** 渐进过程中的音量下发：只改运行中的引擎，不落库、不写播放会话 */
    private fun applyVolumeQuiet(volume: Int) {
        PlayerStateHolder.update { it.copy(volume = volume) }
        // 纯妙播输出时本地解码器必须保持静音
        localPlayer?.volume = if (localOutputActive) volume / 100f else 0f
        miPlayEngine?.setVolume(volume)
        if (dlnaClients.isEmpty()) return
        // DLNA 走 SOAP 请求，按间隔下发，结束时（达到目标）立即下发一次
        val now = SystemClock.elapsedRealtime()
        if (volume >= fadeTargetVolume || now - fadeDlnaPushedAtMs >= FADE_DLNA_PUSH_INTERVAL_MS) {
            fadeDlnaPushedAtMs = now
            dlnaClients.values.forEach { client ->
                scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
            }
        }
    }

    private fun applyVolume(volume: Int) {
        // 手动调音量优先：立即终止进行中的渐进
        fadeJob?.cancel()
        fadeJob = null
        PlayerStateHolder.update { it.copy(volume = volume) }
        PlaybackSessionStore.save(this, PlayerStateHolder.state.value)
        // 纯妙播输出时本地解码器必须保持静音，避免手机与音箱重复出声
        localPlayer?.volume = if (localOutputActive) volume / 100f else 0f
        miPlayEngine?.setVolume(volume)
        dlnaClients.values.forEach { client ->
            scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
        }
        AppLog.i(
            TAG,
            "设置音量=$volume 本地输出=$localOutputActive 播放器音量=${localPlayer?.volume ?: -1f}"
        )
    }

    private fun stopPlayback(notify: Boolean) {
        val before = PlayerStateHolder.state.value
        val playedMs = if (playbackRequestedAtMs > 0L) {
            SystemClock.elapsedRealtime() - playbackRequestedAtMs
        } else 0L
        AppLog.i(
            TAG,
            "[播放] 停止：电台=${before.stationName} 状态=${before.status} " +
                "会话时长=${playedMs}ms 输出=${before.outputs.joinToString { it.deviceName }} " +
                "预缓冲=${timeshift?.summary() ?: "无"} 环境=${DeviceDiagnostics.snapshot(this)}"
        )
        sessionId++
        fadeJob?.cancel()
        fadeJob = null
        playJob?.cancel()
        stopTimeshift("播放停止")
        stopEngines()
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE, error = null) }
        syncMediaSession()
        PlaybackSessionStore.save(this, PlayerStateHolder.state.value)
        com.radio.xiaomiapp.widget.WidgetStateStore.save(this, PlayerStateHolder.state.value)
        RadioWidgetProvider.updateAll(this)
        if (notify) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
            stopSelf()
        }
    }

    private fun stopEngines() {
        audioFocus?.abandon()
        miPlayEngine?.stop()
        miPlayEngine = null
        pcmSink?.release()
        pcmSink = null
        releaseRemoteOutputLocks()
        releaseLocalPlayer()
        releaseDlna()
        relay.stop()
        resetLocalRoute()
        localOutputActive = false
        activeOutputs = emptyList()
    }

    private fun releaseLocalPlayer() {
        localPlayer?.let {
            runCatching {
                it.stop()
                it.release()
            }
        }
        localPlayer = null
    }

    private fun releaseDlna() {
        if (dlnaClients.isEmpty()) return
        val clients = dlnaClients.values.toList()
        dlnaClients.clear()
        clients.forEach { client ->
            scope.launch(Dispatchers.IO) { runCatching { client.stop() } }
        }
    }

    private fun releaseDlna(deviceId: Long) {
        val client = dlnaClients.remove(deviceId) ?: return
        scope.launch(Dispatchers.IO) { runCatching { client.stop() } }
    }

    private fun fail(message: String) {
        AppLog.e(TAG, "播放失败：$message")
        PlayerStateHolder.update {
            it.copy(status = PlayerStateHolder.Status.ERROR, error = message)
        }
        updateNotification("播放失败", message)
    }

    /** ExoPlayer 播放状态名，用于详情日志 */
    private fun playbackStateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "idle"
        Player.STATE_BUFFERING -> "buffering"
        Player.STATE_READY -> "ready"
        Player.STATE_ENDED -> "ended"
        else -> "unknown($state)"
    }

    private fun friendlyError(error: PlaybackException): String = when {
        error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "音频流不存在或已失效"
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "网络连接失败，请检查网络"
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "连接超时，请稍后重试"
        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            "音频流地址失效（服务器返回错误），请换台或重新检测"
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "音频格式不支持"
        else -> "播放失败：${error.errorCodeName}"
    }

    private fun buildSubtitle(station: RadioStation): String = listOfNotNull(
        station.country,
        station.language,
        station.category
    ).filter { it.isNotBlank() }.joinToString(" · ")

    // ============ 通知 ============

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "收音机播放", NotificationManager.IMPORTANCE_LOW).apply {
            description = "网络收音机播放控制"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureForeground(title: String, text: String) {
        if (foregroundStarted) return
        syncMediaSession()
        val notification = buildNotification(title, text)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )
        foregroundStarted = true
    }

    private fun updateNotification(title: String, text: String) {
        syncMediaSession()
        if (!foregroundStarted) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(title, text))
        PlaybackSessionStore.save(this, PlayerStateHolder.state.value)
        com.radio.xiaomiapp.widget.WidgetStateStore.save(this, PlayerStateHolder.state.value)
        RadioWidgetProvider.updateAll(this)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_PLAYER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).apply { action = ACTION_TOGGLE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, PlaybackService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val state = PlayerStateHolder.state.value
        val playing = state.status == PlayerStateHolder.Status.PLAYING ||
            state.status == PlayerStateHolder.Status.BUFFERING ||
            state.status == PlayerStateHolder.Status.CONNECTING
        val toggleIcon = if (playing) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val toggleLabel = if (playing) "暂停" else "播放"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title.ifBlank { getString(R.string.app_name) })
            .setContentText(text)
            .setSubText(state.stationSubtitle.ifBlank { null })
            .setSmallIcon(R.drawable.ic_radio)
            .setLargeIcon(defaultArtwork)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // 媒体通知标准动作：澎湃OS 会据此生成超级岛/媒体播放卡片
            .addAction(toggleIcon, toggleLabel, toggleIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopIntent)

        mediaSession?.let { session ->
            builder.setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
        }

        return builder.build()
    }

    /** 澎湃OS 焦点通知/超级岛由标准 MediaStyle 媒体通知自动生成（官方媒体通知适配方案） */
}
