package com.radio.xiaomiapp.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.xiaomi.MiIOClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * 播放模式：
 * - LOCAL  : 本机 ExoPlayer 在线播放
 * - SPEAKER: 小米 IoT 音箱播放
 */
enum class PlaybackMode { LOCAL, SPEAKER }

/**
 * 统一的播放器门面 —— 屏蔽 LOCAL / SPEAKER 两种播放方式的差异。
 *
 * 生命周期：
 * 1. 在 PlaybackService 中构造 / 持有单例
 * 2. 通过 [setListener] 监听状态回调
 * 3. Activity/Fragment 通过 LiveData 观察 [com.radio.xiaomiapp.ui.player.PlayerViewModel]
 */
@OptIn(markerClass = [UnstableApi::class])
class RadioPlayer(context: Context) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // --- ExoPlayer（本地） ---
    private var exoPlayer: ExoPlayer? = null
    private val exoListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            listenerRef.get()?.let { l ->
                when {
                    isPlaying -> l.onPlay()
                    exoPlayer?.contentPosition == 0L && exoPlayer?.isPlaying == false -> l.onStop()
                    else -> l.onPause()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            listenerRef.get()?.let { l ->
                when (playbackState) {
                    Player.STATE_BUFFERING -> l.onBuffering()
                    Player.STATE_ENDED -> l.onStop()
                    Player.STATE_IDLE -> l.onStop()
                }
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            listenerRef.get()?.onError(error.cause?.message ?: error.message ?: "Unknown error")
        }
    }

    // --- MiIO（音箱） ---
    private var miioClient: MiIOClient? = null
    private var speakerDevice: SpeakerDevice? = null

    /** 当前模式 */
    var playbackMode: PlaybackMode = PlaybackMode.LOCAL
        private set

    /** 当前播放的 URL */
    var currentUrl: String? = null
        private set

    /** 当前音量 0..100 */
    var volume: Int = 50
        private set

    val isPlaying: Boolean
        get() = when (playbackMode) {
            PlaybackMode.LOCAL -> exoPlayer?.isPlaying == true
            PlaybackMode.SPEAKER -> currentUrl != null // speaker 模式无法立即感知 pause/stop
        }

    private var listenerRef = WeakReference<PlaybackListener>(null)

    // ========================== 监听 ==========================

    fun setListener(listener: PlaybackListener?) {
        if (listener == null) listenerRef.clear() else listenerRef = WeakReference(listener)
    }

    // ========================== 模式切换 ==========================

    fun switchToLocal() {
        if (playbackMode == PlaybackMode.LOCAL) return
        val url = currentUrl
        stopSilently()
        playbackMode = PlaybackMode.LOCAL
        url?.let { play(it) }
    }

    fun switchToSpeaker(device: SpeakerDevice) {
        if (playbackMode == PlaybackMode.SPEAKER && speakerDevice?.id == device.id) return
        val url = currentUrl
        stopSilently()
        playbackMode = PlaybackMode.SPEAKER
        speakerDevice = device
        miioClient = MiIOClient(device)
        url?.let { play(it) }
    }

    // ========================== 核心控制 ==========================

    fun play(url: String) {
        currentUrl = url
        listenerRef.get()?.onConnecting()
        when (playbackMode) {
            PlaybackMode.LOCAL -> playLocal(url)
            PlaybackMode.SPEAKER -> playOnSpeaker(url)
        }
    }

    private fun playLocal(url: String) {
        val player = ensureExoPlayer()
        player.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
        player.prepare()
        player.playWhenReady = true
    }

    private fun playOnSpeaker(url: String) {
        val client = miioClient ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                client.connect()
                client.setVolume(volume)
                client.playUrl(url)
            }.onSuccess {
                listenerRef.get()?.onPlay()
            }.onFailure {
                Log.e(TAG, "speaker play failed", it)
                listenerRef.get()?.onError(it.message ?: "speaker play failed")
            }
        }
    }

    fun pause() {
        when (playbackMode) {
            PlaybackMode.LOCAL -> exoPlayer?.pause()
            PlaybackMode.SPEAKER -> {
                val client = miioClient ?: return
                scope.launch(Dispatchers.IO) {
                    runCatching { client.stopPlayback() }
                    listenerRef.get()?.onPause()
                }
            }
        }
    }

    fun resume() {
        when (playbackMode) {
            PlaybackMode.LOCAL -> exoPlayer?.playWhenReady = true
            PlaybackMode.SPEAKER -> currentUrl?.let { playOnSpeaker(it) }
        }
    }

    fun stop() {
        stopSilently()
        currentUrl = null
        listenerRef.get()?.onStop()
    }

    private fun stopSilently() {
        exoPlayer?.stop()
        scope.launch(Dispatchers.IO) {
            runCatching { miioClient?.stopPlayback() }
            runCatching { miioClient?.disconnect() }
        }
    }

    fun setVolume(vol: Int) {
        volume = vol.coerceIn(0, 100)
        when (playbackMode) {
            PlaybackMode.LOCAL -> exoPlayer?.volume = volume / 100f
            PlaybackMode.SPEAKER -> {
                val client = miioClient ?: return
                scope.launch(Dispatchers.IO) { runCatching { client.setVolume(volume) } }
            }
        }
    }

    // ========================== 资源 ==========================

    private fun ensureExoPlayer(): ExoPlayer {
        return exoPlayer ?: ExoPlayer.Builder(appContext).build().also { p ->
            exoPlayer = p
            p.addListener(exoListener)
        }
    }

    /** Activity / Fragment 销毁时清理。 */
    fun release() {
        stopSilently()
        exoPlayer?.removeListener(exoListener)
        exoPlayer?.release()
        exoPlayer = null
        miioClient?.disconnect()
        miioClient = null
        scope.cancel()
    }

    fun currentSource(): RadioSource? = lastSource
    private var lastSource: RadioSource? = null

    fun playSource(source: RadioSource) {
        lastSource = source
        play(source.streamUrl)
    }

    companion object {
        private const val TAG = "RadioPlayer"
    }

    /**
     * 播放状态回调。所有回调均在主线程触发。
     */
    interface PlaybackListener {
        fun onPlay()
        fun onPause()
        fun onStop()
        fun onBuffering()
        fun onConnecting()
        fun onError(message: String)
    }
}
