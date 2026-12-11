package com.radio.xiaomiapp.casting

import com.suitius.dlnacast.audio.MiPlayPcmBus
import java.nio.ByteBuffer

/**
 * 从 ExoPlayer 的 TeeAudioProcessor 接收 48kHz/16bit PCM，
 * 转换为立体声后写入 MiPlay 会话缓冲。
 * 版本：0.1.7
 */
class MiPlayPcmSink : androidx.media3.exoplayer.audio.TeeAudioProcessor.AudioBufferSink {

    @Volatile
    private var channelCount: Int = 2

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.channelCount = channelCount
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!buffer.hasRemaining()) return
        val copy = ByteArray(buffer.remaining())
        buffer.duplicate().get(copy)
        val stereo = when {
            channelCount <= 1 -> monoToStereo(copy)
            channelCount > 2 -> firstTwoChannels(copy)
            else -> copy
        }
        MiPlayPcmBus.offerPcm(stereo)
    }

    private fun monoToStereo(mono: ByteArray): ByteArray {
        val out = ByteArray(mono.size * 2)
        var src = 0
        var dst = 0
        while (src + 1 < mono.size) {
            out[dst] = mono[src]
            out[dst + 1] = mono[src + 1]
            out[dst + 2] = mono[src]
            out[dst + 3] = mono[src + 1]
            src += 2
            dst += 4
        }
        return out
    }

    private fun firstTwoChannels(multi: ByteArray): ByteArray {
        val frameBytes = channelCount * 2
        if (frameBytes <= 4) return multi
        val frames = multi.size / frameBytes
        val out = ByteArray(frames * 4)
        var src = 0
        var dst = 0
        repeat(frames) {
            out[dst] = multi[src]
            out[dst + 1] = multi[src + 1]
            out[dst + 2] = multi[src + 2]
            out[dst + 3] = multi[src + 3]
            src += frameBytes
            dst += 4
        }
        return out
    }
}
