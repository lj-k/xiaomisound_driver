package com.radio.xiaomiapp.casting

import android.content.Context
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor

/**
 * ExoPlayer 音频输出：先重采样到 48kHz，再分流一份 PCM 给 MiPlay，本地仍正常出声。
 * 版本：0.1.7
 */
class MiPlayRenderersFactory(
    context: Context,
    sink: TeeAudioProcessor.AudioBufferSink
) : DefaultRenderersFactory(context) {

    private val tee = TeeAudioProcessor(sink)

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val sonic = SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(sonic, tee))
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}
