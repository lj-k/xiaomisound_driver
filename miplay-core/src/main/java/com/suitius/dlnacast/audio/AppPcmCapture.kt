package com.suitius.dlnacast.audio

import android.content.Context
import android.media.projection.MediaProjection
import java.util.concurrent.CopyOnWriteArrayList

/**
 * MiPlay 发送端 PCM 注入 shim。
 * 上游 MiPlayCastSession 通过 RootPlaybackAudioCapture 启动“捕获”；
 * 本实现不抓系统声音，而是把本 App ExoPlayer 分流出来的 PCM 写入会话缓冲。
 * 版本：0.1.7
 */
interface PcmAudioCapture : AutoCloseable {
    val supportsUidFilter: Boolean
    val failureMessage: String?
        get() = null
    fun start()
    suspend fun setMatchingUid(matchingUid: Int?)
}

data class RoutedPcmOutput(
    val buffer: PcmFrameBuffer,
    val route: AudioChannelRoute
)

/** App 内部 PCM 总线：ExoPlayer Tee 写入，MiPlay 会话读取。 */
object MiPlayPcmBus {
    private val outputs = CopyOnWriteArrayList<RoutedPcmOutput>()

    fun attach(targets: List<RoutedPcmOutput>) {
        targets.forEach { target ->
            if (outputs.none { it.buffer === target.buffer }) outputs += target
        }
    }

    fun detach(targets: List<RoutedPcmOutput>) {
        targets.forEach { target -> outputs.removeAll { it.buffer === target.buffer } }
    }

    fun clear() {
        outputs.clear()
    }

    fun offerPcm(bytes: ByteArray) {
        if (bytes.isEmpty() || outputs.isEmpty()) return
        outputs.forEach { target ->
            target.buffer.offer(target.route.applyToStereoPcm16(bytes))
        }
    }
}

/**
 * 同名替换上游 Root 捕获：MiPlayCastSession 以 rootCapture=true 创建本类，
 * 实际只把 outputs 挂到 App PCM 总线，不需要 Root。
 */
class RootPlaybackAudioCapture(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val outputs: List<RoutedPcmOutput>
) : PcmAudioCapture {
    init {
        require(outputs.isNotEmpty()) { "至少需要一个 PCM 输出" }
    }

    override val supportsUidFilter: Boolean = false
    override var failureMessage: String? = null
        private set

    override fun start() {
        MiPlayPcmBus.attach(outputs)
    }

    override suspend fun setMatchingUid(matchingUid: Int?) = Unit

    override fun close() {
        MiPlayPcmBus.detach(outputs)
    }
}

/**
 * 同名替换上游 MediaProjection 捕获：本 App 不使用系统音频捕获。
 * 仅用于满足 MiPlayCastSession 的编译依赖，实际不会走此分支。
 */
class PlaybackAudioCapture(
    @Suppress("UNUSED_PARAMETER") context: Context,
    @Suppress("UNUSED_PARAMETER") projection: MediaProjection,
    @Suppress("UNUSED_PARAMETER") outputs: List<RoutedPcmOutput>,
    @Suppress("UNUSED_PARAMETER") onProjectionStopped: () -> Unit,
    matchingUid: Int? = null
) : PcmAudioCapture {
    override val supportsUidFilter: Boolean = false

    override fun start() {
        error("MiPlay 直投使用 App PCM 注入，不启用系统音频捕获")
    }

    override suspend fun setMatchingUid(matchingUid: Int?) = Unit

    override fun close() = Unit
}
