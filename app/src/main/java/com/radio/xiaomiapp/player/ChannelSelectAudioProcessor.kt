package com.radio.xiaomiapp.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.radio.xiaomiapp.core.model.ChannelMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 本地播放声道选择：把任意声道数的 16bit PCM 映射为立体声。
 * 单声道复制到左右；多声道取前两声道；按模式输出左/右/混合。
 * 版本：0.01
 */
class ChannelSelectAudioProcessor(
    private val mode: ChannelMode
) : BaseAudioProcessor() {

    private var inputChannelCount = 2

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        inputChannelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            2,
            C.ENCODING_PCM_16BIT
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = inputChannelCount * 2
        val frames = inputBuffer.remaining() / frameBytes
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val output = replaceOutputBuffer(frames * 4)
        output.order(ByteOrder.LITTLE_ENDIAN)
        val source = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            val first = source.short.toInt()
            val second = if (inputChannelCount >= 2) source.short.toInt() else first
            for (index in 2 until inputChannelCount) source.short
            val left: Int
            val right: Int
            when (mode) {
                ChannelMode.STEREO -> {
                    left = first
                    right = second
                }
                ChannelMode.LEFT -> {
                    left = first
                    right = first
                }
                ChannelMode.RIGHT -> {
                    left = second
                    right = second
                }
                ChannelMode.MIX -> {
                    val mixed = ((first + second) / 2).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    left = mixed
                    right = mixed
                }
            }
            output.putShort(left.toShort())
            output.putShort(right.toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }
}
