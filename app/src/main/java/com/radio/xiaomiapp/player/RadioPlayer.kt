package com.radio.xiaomiapp.player

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.xiaomi.MiIOClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 统一播放器 - 支持本地播放和小爱音箱播放
 * version: 0.0.1
 */
class RadioPlayer(private val context: Context) {

    companion object {
        private const val TAG = "RadioPlayer"
        const val MODE_LOCAL = "local"
        const val MODE_SPEAKER = "speaker"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ExoPlayer 本地播放器
    private var localPlayer: ExoPlayer? = null

    // 小爱音箱客户端
    private var miioClient: MiIOClient? = null
    private var currentSpeaker: SpeakerDevice? = null

    // 当前播放状态
    var playbackMode: String = MODE_LOCAL
        private set
    var currentUrl: String? = null
        private set
    var isPlaying: Boolean = false
        private set

    private val listeners = mutableListOf<PlaybackListener>()

    /**
     * 播放URL音频
     */
    fun play(url: String, mode: String = playbackMode, speaker: SpeakerDevice? = null) {
        stop()

        currentUrl = url
        playbackMode = mode

        when (mode) {
            MODE_LOCAL -> playLocally(url)
            MODE_SPEAKER -> {
                this.currentSpeaker = speaker
                speaker?.let { playOnSpeaker(url, it) }
            }
        }
    }

    /**
     * 切换播放设备
     */
    fun switchToLocal() {
        if (playbackMode == MODE_SPEAKER) {
            val url = currentUrl ?: return
            stop()
            playbackMode = MODE_LOCAL
            playLocally(url)
        }
    }

    fun switchToSpeaker(speaker: SpeakerDevice) {
        val url = currentUrl ?: return
        stop()
        playbackMode = MODE_SPEAKER
        playOnSpeaker(url, speaker)
    }

    /**
     * 暂停
     */
    fun pause() {
        when (playbackMode) {
            MODE_LOCAL -> localPlayer?.pause()
            MODE_SPEAKER -> {
                scope.launch {
                    miioClient?.stopPlayback()
                }
            }
        }
        isPlaying = false
        notifyPause()
    }

    /**
     * 停止
     */
    fun stop() {
        scope.launch {
            when (playbackMode) {
                MODE_LOCAL -> {
                    localPlayer?.stop()
                    localPlayer?.release()
                    localPlayer = null
                }
                MODE_SPEAKER -> {
                    miioClient?.stopPlayback()
                    miioClient?.disconnect()
                    miioClient = null
                }
            }
            isPlaying = false
            notifyStop()
        }
    }

    /**
     * 恢复播放
     */
    fun resume() {
        when (playbackMode) {
            MODE_LOCAL -> localPlayer?.play()
            // 音箱模式下需要重新play url
            MODE_SPEAKER -> {
                val url = currentUrl
                val speaker = currentSpeaker
                if (url != null && speaker != null) {
                    playOnSpeaker(url, speaker)
                }
            }
        }
        isPlaying = true
        notifyPlay()
    }

    fun isReady(): Boolean = when (playbackMode) {
        MODE_LOCAL -> localPlayer != null
        MODE_SPEAKER -> miioClient != null
        else -> false
    }

    fun getPlaybackPosition(): Long = localPlayer?.currentPosition ?: 0L

    fun getDuration(): Long = localPlayer?.duration ?: 0L

    fun getBufferedPosition(): Long = localPlayer?.bufferedPosition ?: 0L

    /**
     * 设置音量
     */
    fun setVolume(volume: Float) {
        when (playbackMode) {
            MODE_LOCAL -> localPlayer?.volume = volume
            MODE_SPEAKER -> {
                scope.launch {
                    miioClient?.setVolume((volume * 100).toInt())
                }
            }
        }
    }

    // ============ 本地播放 ============

    private fun playLocally(url: String) {
        try {
            localPlayer = ExoPlayer.Builder(context).build().apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_READY -> {
                                this@RadioPlayer.isPlaying = true
                                notifyPlay()
                            }
                            Player.STATE_ENDED -> {
                                this@RadioPlayer.isPlaying = false
                                notifyStop()
                            }
                            Player.STATE_BUFFERING -> {
                                notifyBuffering()
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.e(TAG, "Playback error: ${error.message}")
                        this@RadioPlayer.isPlaying = false
                        notifyError(error.message ?: "Unknown error")
                    }
                })
            }

            localPlayer?.setMediaItem(MediaItem.fromUri(url))
            localPlayer?.prepare()
            localPlayer?.play()
        } catch (e: Exception) {
            Log.e(TAG, "Local playback failed", e)
            notifyError(e.message ?: "Local playback failed")
        }
    }

    // ============ 音箱播放 ============

    private fun playOnSpeaker(url: String, speaker: SpeakerDevice) {
        scope.launch {
            try {
                miioClient = MiIOClient(speaker)
                notifyConnecting()

                val connected = miioClient?.connect() ?: false
                if (!connected) {
                    notifyError("无法连接到音箱 ${speaker.name}")
                    return@launch
                }

                val success = miioClient?.playUrl(url) ?: false
                if (success) {
                    isPlaying = true
                    notifyPlay()
                } else {
                    notifyError("音箱播放失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Speaker playback failed", e)
                notifyError(e.message ?: "Speaker playback failed")
            }
        }
    }

    // ============ Listener管理 ============

    fun addListener(listener: PlaybackListener) {
        listeners.add(listener)
    }

    fun removeListener(listener: PlaybackListener) {
        listeners.remove(listener)
    }

    private fun notifyPlay() {
        listeners.forEach { it.onPlay() }
    }

    private fun notifyPause() {
        listeners.forEach { it.onPause() }
    }

    private fun notifyStop() {
        listeners.forEach { it.onStop() }
    }

    private fun notifyBuffering() {
        listeners.forEach { it.onBuffering() }
    }

    private fun notifyConnecting() {
        listeners.forEach { it.onConnecting() }
    }

    private fun notifyError(message: String) {
        listeners.forEach { it.onError(message) }
    }
}

/**
 * 播放状态监听器
 */
interface PlaybackListener {
    fun onPlay() {}
    fun onPause() {}
    fun onStop() {}
    fun onBuffering() {}
    fun onConnecting() {}
    fun onError(message: String) {}
}
