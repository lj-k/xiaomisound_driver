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
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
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
import androidx.media3.exoplayer.ExoPlayer
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.casting.MiPlayEngine
import com.radio.xiaomiapp.casting.MiPlayPcmSink
import com.radio.xiaomiapp.casting.MiPlayRenderersFactory
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.DlnaClient
import com.radio.xiaomiapp.sources.PlaylistParser
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.widget.RadioWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放前台服务：本地 ExoPlayer 与 DLNA 音箱播放
 * 0.1.3：规范化 MediaStyle 媒体通知，澎湃OS/红米K60U 超级岛将自动展示播放卡片。
 * 版本：0.1.7
 */
class PlaybackService : Service() {

    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL_ID = "radio_playback"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY = "com.radio.xiaomiapp.action.PLAY"
        const val ACTION_PAUSE = "com.radio.xiaomiapp.action.PAUSE"
        const val ACTION_RESUME = "com.radio.xiaomiapp.action.RESUME"
        const val ACTION_TOGGLE = "com.radio.xiaomiapp.action.TOGGLE"
        const val ACTION_STOP = "com.radio.xiaomiapp.action.STOP"
        const val ACTION_VOLUME = "com.radio.xiaomiapp.action.VOLUME"
        const val ACTION_PREPARE_TIMESHIFT = "com.radio.xiaomiapp.action.PREPARE_TIMESHIFT"

        const val EXTRA_STATION_ID = "station_id"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_VOLUME = "volume"
        const val EXTRA_FROM_SCHEDULE = "from_schedule"
        const val EXTRA_USE_TIMESHIFT = "use_timeshift"
        const val EXTRA_PRELOAD_MINUTES = "preload_minutes"

        fun play(
            context: Context,
            stationId: Long,
            deviceId: Long?,
            volume: Int? = null,
            useTimeshift: Boolean = false
        ): Boolean {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PLAY
                putExtra(EXTRA_STATION_ID, stationId)
                putExtra(EXTRA_DEVICE_ID, deviceId ?: -1L)
                putExtra(EXTRA_USE_TIMESHIFT, useTimeshift)
                if (volume != null) putExtra(EXTRA_VOLUME, volume)
            }
            return start(context, intent)
        }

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
    private var dlnaClient: DlnaClient? = null
    private val relay = LocalRelayServer()
    private var playJob: Job? = null
    private var sessionId = 0
    private var foregroundStarted = false
    private var mediaSession: MediaSessionCompat? = null
    private var audioFocus: AudioFocusManager? = null
    private var timeshift: TimeshiftRelay? = null
    private var timeshiftStationId: Long = -1L
    private var timeshiftWakeLock: PowerManager.WakeLock? = null
    private var miPlayEngine: MiPlayEngine? = null

    /** 媒体通知的大图：无专辑图时使用应用图标，保证超级岛播放卡片完整 */
    private val defaultArtwork by lazy {
        runCatching { BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher) }.getOrNull()
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        setupMediaSession()
        setupAudioFocus()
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
                val deviceId = intent.getLongExtra(EXTRA_DEVICE_ID, -1).takeIf { it > 0 }
                val volume = intent.getIntExtra(EXTRA_VOLUME, -1)
                val useTimeshift = intent.getBooleanExtra(EXTRA_USE_TIMESHIFT, false)
                if (volume in 0..100) {
                    PlayerStateHolder.update { it.copy(volume = volume) }
                }
                if (stationId > 0) startPlayback(stationId, deviceId, useTimeshift)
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
        playJob?.cancel()
        stopTimeshift()
        miPlayEngine?.stop()
        miPlayEngine = null
        releaseLocalPlayer()
        relay.stop()
        val dlna = dlnaClient
        dlnaClient = null
        if (dlna != null) scope.launch(Dispatchers.IO) { runCatching { dlna.stop() } }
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
                if (PlayerStateHolder.state.value.mode == PlayerStateHolder.Mode.SPEAKER) {
                    val client = dlnaClient
                    if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.pause() } }
                    PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PAUSED) }
                    updateNotification(PlayerStateHolder.state.value.stationName, "焦点丢失，已暂停")
                }
            },
            onResume = {
                if (PlayerStateHolder.state.value.mode == PlayerStateHolder.Mode.SPEAKER) {
                    val client = dlnaClient
                    if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.play() } }
                    PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING) }
                    updateNotification(PlayerStateHolder.state.value.stationName, "焦点恢复，继续播放")
                }
            },
            onDuck = {
                val client = dlnaClient
                if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.setVolume(20) } }
            },
            onUnduck = {
                val client = dlnaClient
                val volume = PlayerStateHolder.state.value.volume
                if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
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
        stopTimeshift()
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
                if (relay.start(resolved, station.bitrate)) {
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

    private fun stopTimeshift() {
        timeshift?.stop()
        timeshift = null
        timeshiftStationId = -1L
        releaseTimeshiftWakeLock()
    }

    /** 预缓冲/延迟播放期间保持 CPU 与网络唤醒，避免锁屏后录制中断 */
    private fun acquireTimeshiftWakeLock() {
        if (timeshiftWakeLock?.isHeld == true) return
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

    private fun releaseTimeshiftWakeLock() {
        runCatching { timeshiftWakeLock?.takeIf { it.isHeld }?.release() }
        timeshiftWakeLock = null
    }

    private fun startPlayback(stationId: Long, deviceId: Long?, useTimeshift: Boolean = false) {
        playJob?.cancel()
        sessionId++
        val currentSession = sessionId
        val relay = timeshift
        val canUseTimeshift = useTimeshift && relay != null && relay.isReady &&
            timeshiftStationId == stationId
        if (!canUseTimeshift) stopTimeshift()

        playJob = scope.launch {
            try {
                stopEngines()
                PlayerStateHolder.update {
                    it.copy(
                        stationId = stationId,
                        status = PlayerStateHolder.Status.CONNECTING,
                        error = null
                    )
                }
                updateNotification("正在连接…", "")

                val app = application as RadioApplication
                val (station, device) = withContext(Dispatchers.IO) {
                    val station = app.stationRepository.getById(stationId)
                    val device = deviceId?.let { app.speakerRepository.getById(it) }
                    station to device
                }
                if (station == null) {
                    fail("电台不存在，可能已被删除")
                    return@launch
                }
                if (currentSession != sessionId) return@launch

                AppLog.i(TAG, "播放 ${station.name} mode=${if (device != null) "speaker" else "local"}")
                PlayerStateHolder.update {
                    it.copy(
                        stationId = station.id,
                        stationName = station.name,
                        stationSubtitle = buildSubtitle(station),
                        deviceId = device?.id ?: -1,
                        deviceName = device?.name ?: "手机本地",
                        mode = if (device != null) PlayerStateHolder.Mode.SPEAKER else PlayerStateHolder.Mode.LOCAL,
                        error = null
                    )
                }
                updateNotification(station.name, "正在缓冲…")

                val timeshiftUrl = if (canUseTimeshift) relay?.streamUrl() else null
                if (canUseTimeshift && timeshiftUrl == null) {
                    AppLog.w(TAG, "预缓冲地址不可用，回退实时流")
                    stopTimeshift()
                }
                val resolvedUrl = timeshiftUrl ?: withContext(Dispatchers.IO) {
                    PlaylistParser.resolvePlayableUrl(station.streamUrl)
                }
                if (currentSession != sessionId) return@launch
                if (timeshiftUrl != null) {
                    AppLog.i(TAG, "使用预缓冲延迟流 ${station.name}")
                }

                if (device != null && device.supportsMiPlay) {
                    playMiPlay(station, resolvedUrl, device, currentSession)
                } else if (device != null && device.canCast) {
                    if (resolvedUrl.contains(".m3u8", true)) {
                        AppLog.w(TAG, "HLS 流不被 DLNA 支持，回退本地播放")
                        playLocal(station, resolvedUrl)
                        PlayerStateHolder.update { it.copy(error = "该电台为 HLS 流，音箱不支持，已切换手机播放") }
                    } else {
                        val success = playOnSpeaker(station, resolvedUrl, device)
                        if (!success) {
                            AppLog.w(TAG, "音箱播放失败，降级手机本地")
                            playLocal(station, resolvedUrl)
                            PlayerStateHolder.update { it.copy(error = "音箱连接失败，已切换手机播放") }
                        }
                    }
                } else {
                    if (device != null) {
                        AppLog.w(
                            TAG,
                            "设备 ${device.name}(${device.ipAddress}) 缺少 DLNA 控制地址，回退手机播放"
                        )
                        PlayerStateHolder.update { it.copy(error = "该设备未提供 DLNA 控制地址，已使用手机播放") }
                    }
                    playLocal(station, resolvedUrl)
                }
                withContext(Dispatchers.IO) { app.stationRepository.markPlayed(station.id) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 快速切台时旧任务被取消是正常流程，不能当成播放失败提示
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "播放流程异常", e)
                fail(e.message ?: "播放失败")
            }
        }
    }

    private suspend fun playMiPlay(
        station: RadioStation,
        url: String,
        device: SpeakerDevice,
        currentSession: Int
    ) {
        releaseDlna()
        relay.stop()
        withContext(Dispatchers.Main.immediate) {
            releaseLocalPlayer()
            val sink = MiPlayPcmSink()
            val player = ExoPlayer.Builder(
                this@PlaybackService,
                MiPlayRenderersFactory(this@PlaybackService, sink)
            ).build()
            localPlayer = player
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> PlayerStateHolder.update {
                            it.copy(status = PlayerStateHolder.Status.BUFFERING)
                        }
                        Player.STATE_READY -> PlayerStateHolder.update {
                            if (it.mode == PlayerStateHolder.Mode.MIPLAY) {
                                it.copy(status = PlayerStateHolder.Status.PLAYING)
                            } else it
                        }
                        Player.STATE_ENDED -> PlayerStateHolder.update {
                            it.copy(status = PlayerStateHolder.Status.IDLE)
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    AppLog.e(TAG, "MiPlay 本地解码错误: ${error.errorCodeName}", error)
                    PlayerStateHolder.update {
                        it.copy(status = PlayerStateHolder.Status.ERROR, error = friendlyError(error))
                    }
                }
            })
            // 本地静音，声音只走音箱；失败时再恢复本地音量
            player.volume = 0f
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
        }

        val engine = MiPlayEngine(this@PlaybackService)
        miPlayEngine = engine
        val castDevice = com.radio.xiaomiapp.casting.CastDevice(
            id = "miplay:${device.ipAddress}",
            name = device.name,
            protocol = com.radio.xiaomiapp.casting.CastProtocol.MIPLAY,
            host = device.ipAddress,
            canPlay = true
        )
        val result = engine.start(castDevice) { status ->
            updateNotification(station.name, "妙播直连：$status")
        }
        if (currentSession != sessionId) {
            engine.stop()
            return
        }
        if (result.isFailure) {
            val message = result.exceptionOrNull()?.message ?: "未知错误"
            AppLog.e(TAG, "MiPlay 直投失败 ${device.name}: $message")
            engine.stop()
            miPlayEngine = null
            withContext(Dispatchers.Main.immediate) {
                localPlayer?.volume = PlayerStateHolder.state.value.volume / 100f
            }
            PlayerStateHolder.update {
                it.copy(
                    mode = PlayerStateHolder.Mode.LOCAL,
                    deviceId = -1,
                    deviceName = "手机本地",
                    status = PlayerStateHolder.Status.PLAYING,
                    error = "小米妙播直连失败，已切换手机播放：$message"
                )
            }
            updateNotification(station.name, "妙播失败，手机播放")
        } else {
            PlayerStateHolder.update {
                it.copy(
                    mode = PlayerStateHolder.Mode.MIPLAY,
                    deviceId = device.id,
                    deviceName = device.name,
                    status = PlayerStateHolder.Status.PLAYING,
                    error = null
                )
            }
            updateNotification(station.name, "小米妙播直连：${device.name}")
            AppLog.i(TAG, "MiPlay 直投已建立 ${device.name}(${device.ipAddress})")
        }
    }

    private suspend fun playLocal(station: RadioStation, url: String) {
        releaseDlna()
        relay.stop()
        withContext(Dispatchers.Main.immediate) {
            releaseLocalPlayer()
            val attributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            val player = ExoPlayer.Builder(this@PlaybackService)
                .setAudioAttributes(attributes, true)
                .build()
            localPlayer = player
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.BUFFERING) }
                            updateNotification(station.name, "缓冲中…")
                        }
                        Player.STATE_READY -> {
                            PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING) }
                            updateNotification(station.name, "手机播放中")
                        }
                        Player.STATE_ENDED -> {
                            PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE) }
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING) }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    AppLog.e(TAG, "本地播放错误: ${error.errorCodeName}", error)
                    PlayerStateHolder.update {
                        it.copy(status = PlayerStateHolder.Status.ERROR, error = friendlyError(error))
                    }
                    updateNotification(station.name, "播放失败")
                }
            })
            player.setMediaItem(MediaItem.fromUri(url))
            player.volume = PlayerStateHolder.state.value.volume / 100f
            player.prepare()
            player.play()
            PlayerStateHolder.update {
                it.copy(
                    mode = PlayerStateHolder.Mode.LOCAL,
                    deviceName = "手机本地",
                    deviceId = -1,
                    status = PlayerStateHolder.Status.BUFFERING
                )
            }
        }
    }

    private suspend fun playOnSpeaker(station: RadioStation, url: String, device: SpeakerDevice): Boolean {
        releaseLocalPlayer()
        if (!relay.start()) {
            AppLog.e(TAG, "无法启动本机音频中继")
            return false
        }
        val localUrl = relay.localStreamUrl(url)
        if (localUrl == null) {
            AppLog.e(TAG, "无法获取本机局域网地址")
            return false
        }
        audioFocus?.request()
        AppLog.i(TAG, "音箱拉流地址=$localUrl")

        val client = DlnaClient(device.dlnaControlUrl!!, device.dlnaRenderingControlUrl)
        dlnaClient = client
        PlayerStateHolder.update {
            it.copy(
                mode = PlayerStateHolder.Mode.SPEAKER,
                deviceId = device.id,
                deviceName = device.name,
                status = PlayerStateHolder.Status.CONNECTING
            )
        }

        val setUri = client.setAvTransportUri(localUrl)
        if (setUri.isFailure) {
            AppLog.w(TAG, "音箱不接受该音频流: ${setUri.exceptionOrNull()?.message}")
            return false
        }
        val play = client.play()
        if (play.isFailure) {
            AppLog.w(TAG, "音箱播放失败: ${play.exceptionOrNull()?.message}")
            return false
        }
        val volume = PlayerStateHolder.state.value.volume
        client.setVolume(volume)
        PlayerStateHolder.update {
            it.copy(status = PlayerStateHolder.Status.PLAYING, error = null)
        }
        updateNotification(station.name, "小爱音箱：${device.name}")
        AppLog.i(TAG, "DLNA 播放已下发")

        // 延迟轮询状态，发现异常时给出提示
        launchStatusPolling(client, station.name)
        return true
    }

    private fun launchStatusPolling(client: DlnaClient, stationName: String) {
        val mySession = sessionId
        scope.launch {
            repeat(3) { index ->
                kotlinx.coroutines.delay(if (index == 0) 5000 else 15000)
                if (mySession != sessionId || client !== dlnaClient) return@launch
                if (PlayerStateHolder.state.value.mode != PlayerStateHolder.Mode.SPEAKER) return@launch
                val state = client.getTransportState().getOrNull()
                AppLog.d(TAG, "DLNA 状态=$state")
                if (state == null) {
                    if (index == 0) {
                        PlayerStateHolder.update { it.copy(error = "无法读取音箱播放状态，请确认音箱已开启 DLNA") }
                    }
                } else if (state.contains("STOPPED") &&
                    PlayerStateHolder.state.value.status == PlayerStateHolder.Status.PLAYING
                ) {
                    PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE, error = "音箱已停止播放") }
                    return@launch
                }
            }
        }
    }

    private fun pausePlayback() {
        val state = PlayerStateHolder.state.value
        if (state.status != PlayerStateHolder.Status.PLAYING && state.status != PlayerStateHolder.Status.BUFFERING) return
        if (state.mode == PlayerStateHolder.Mode.MIPLAY) {
            localPlayer?.pause()
            miPlayEngine?.pause()
        } else if (state.mode == PlayerStateHolder.Mode.LOCAL) {
            localPlayer?.pause()
        } else {
            val client = dlnaClient
            if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.pause() } }
        }
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PAUSED) }
        updateNotification(state.stationName, "已暂停")
    }

    private fun resumePlayback() {
        val state = PlayerStateHolder.state.value
        when (state.mode) {
            PlayerStateHolder.Mode.LOCAL -> {
                if (localPlayer == null) {
                    // 引擎已被释放（如进程重建/播放结束），按原状态重新拉流
                    if (state.stationId > 0) {
                        startPlayback(state.stationId, null)
                    }
                    return
                }
                localPlayer?.play()
            }
            PlayerStateHolder.Mode.SPEAKER -> {
                val client = dlnaClient
                if (client == null) {
                    if (state.stationId > 0) {
                        startPlayback(state.stationId, state.deviceId.takeIf { it > 0 })
                    }
                    return
                }
                scope.launch(Dispatchers.IO) { runCatching { client.play() } }
            }
            PlayerStateHolder.Mode.MIPLAY -> {
                if (miPlayEngine == null) {
                    if (state.stationId > 0) {
                        startPlayback(state.stationId, state.deviceId.takeIf { it > 0 })
                    }
                    return
                }
                localPlayer?.play()
                miPlayEngine?.resume()
            }
        }
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.PLAYING, error = null) }
        updateNotification(state.stationName, "播放中")
    }

    private fun togglePlayback() {
        when (PlayerStateHolder.state.value.status) {
            PlayerStateHolder.Status.PLAYING, PlayerStateHolder.Status.BUFFERING -> pausePlayback()
            PlayerStateHolder.Status.PAUSED -> resumePlayback()
            else -> stopPlayback(notify = true)
        }
    }

    private fun applyVolume(volume: Int) {
        PlayerStateHolder.update { it.copy(volume = volume) }
        if (PlayerStateHolder.state.value.mode == PlayerStateHolder.Mode.MIPLAY) {
            miPlayEngine?.setVolume(volume)
            localPlayer?.volume = 0f
            return
        }
        localPlayer?.volume = volume / 100f
        val client = dlnaClient
        if (client != null) scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
    }

    private fun stopPlayback(notify: Boolean) {
        sessionId++
        playJob?.cancel()
        stopTimeshift()
        stopEngines()
        PlayerStateHolder.update { it.copy(status = PlayerStateHolder.Status.IDLE, error = null) }
        syncMediaSession()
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
        releaseLocalPlayer()
        releaseDlna()
        relay.stop()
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
        val client = dlnaClient ?: return
        dlnaClient = null
        scope.launch(Dispatchers.IO) { runCatching { client.stop() } }
    }

    private fun fail(message: String) {
        AppLog.e(TAG, "播放失败：$message")
        PlayerStateHolder.update {
            it.copy(status = PlayerStateHolder.Status.ERROR, error = message)
        }
        updateNotification("播放失败", message)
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
