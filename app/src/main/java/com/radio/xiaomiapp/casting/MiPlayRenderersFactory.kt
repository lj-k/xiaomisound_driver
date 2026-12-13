package com.radio.xiaomiapp.casting

import android.content.Context
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.player.ChannelSelectAudioProcessor

/**
 * ExoPlayer 音频输出：重采样到 48kHz，可选分流 PCM 给妙播，并按本地声道设置输出。
 * 版本：0.3.0
 */
class MiPlayRenderersFactory(
    context: Context,
    sink: TeeAudioProcessor.AudioBufferSink? = null,
    private val localChannels: ChannelMode? = null
) : DefaultRenderersFactory(context) {

    private val tee = sink?.let { TeeAudioProcessor(it) }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val processors = mutableListOf<AudioProcessor>()
        processors += SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }
        tee?.let { processors += it }
        if (localChannels != null && localChannels != ChannelMode.STEREO) {
            processors += ChannelSelectAudioProcessor(localChannels)
        }
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(processors.toTypedArray())
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}
