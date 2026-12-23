package com.radio.xiaomiapp.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.media3.exoplayer.ExoPlayer
import com.radio.xiaomiapp.core.log.AppLog

/**
 * 音频链路诊断：把“有没有声音”拆成可核对的事实。
 *
 * 一次输出包括：系统媒体音量与静音、当前音频输出设备、音频模式与路由开关、
 * 播放器音量、音频会话、解码出的轨道、缓冲与位置。缺少任何一项，
 * 日志里就无法区分“没解出音频”“音量为 0”“路由到蓝牙”还是“流本身无声”。
 * 版本：0.01
 */
object AudioDiagnostics {

    fun log(context: Context, tag: String, player: ExoPlayer?, reason: String) {
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            } else {
                0
            }
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .joinToString("、") { "${typeName(it.type)}(${it.productName})" }
                .ifBlank { "无" }
            val groups = player?.currentTracks?.groups.orEmpty()
            val tracks = groups.groupBy { it.type }
                .entries
                .joinToString("、") { (type, list) ->
                    "${trackTypeName(type)}组=${list.size}支持=${list.count { it.isSupported }}"
                }
                .ifBlank { "无轨道" }
            val sessionId = player?.audioSessionId ?: 0
            val playerVolume = player?.volume ?: -1f
            val position = runCatching { player?.currentPosition ?: -1L }.getOrDefault(-1L)
            val buffered = player?.bufferedPercentage ?: -1
            AppLog.i(
                tag,
                "音频诊断[$reason] 媒体音量=$volume/$max(最小$min) 系统正在出声=${audio.isMusicActive} " +
                    "模式=${audio.mode} 扬声器=${audio.isSpeakerphoneOn} 蓝牙A2DP=${audio.isBluetoothA2dpOn} " +
                    "输出设备=[$outputs] 播放器音量=$playerVolume 会话=$sessionId " +
                    "轨道=[$tracks] 位置=$position 缓冲=$buffered%"
            )
        }.onFailure { AppLog.w(tag, "音频诊断失败：${it.message}") }
    }

    private fun typeName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "听筒"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙SCO"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳麦"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB耳麦"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_HEARING_AID -> "助听器"
        else -> "类型$type"
    }

    private fun trackTypeName(type: Int): String = when (type) {
        androidx.media3.common.C.TRACK_TYPE_AUDIO -> "音频"
        androidx.media3.common.C.TRACK_TYPE_VIDEO -> "视频"
        androidx.media3.common.C.TRACK_TYPE_TEXT -> "字幕"
        else -> "其他"
    }
}
