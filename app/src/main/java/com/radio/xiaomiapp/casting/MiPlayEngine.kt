package com.radio.xiaomiapp.casting

import android.content.Context
import com.suitius.dlnacast.audio.AudioChannelRoute
import com.suitius.dlnacast.audio.MiPlayPcmBus
import com.suitius.dlnacast.miplay.MiPlayCastSession
import com.suitius.dlnacast.model.DlnaRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * MiPlay 直投会话：直接调用 third_party/miplayforwindows 的上游 MiPlayCastSession，
 * 只把音频捕获替换为 App PCM 注入。
 * 版本：0.1.7
 */
class MiPlayEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: MiPlayCastSession? = null

    suspend fun start(
        device: CastDevice,
        report: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        stop()
        val host = device.host
        if (host.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("MiPlay 设备缺少 IP"))
        }
        val renderer = DlnaRenderer(
            id = device.id,
            name = device.name,
            descriptionUrl = "miplay://$host",
            host = host,
            avTransportControlUrl = "",
            renderingControlUrl = null,
            connectionManagerControlUrl = null
        )
        val created = MiPlayCastSession(
            context = context,
            renderers = listOf(renderer),
            projection = null,
            onProjectionStopped = {},
            channelRoutes = listOf(AudioChannelRoute.Stereo),
            playbackDelayMicroseconds = 1_000_000,
            rootCapture = true,
            report = report
        )
        session = created
        runCatching { created.start() }
    }

    fun stop() {
        runCatching { session?.close() }
        session = null
        MiPlayPcmBus.clear()
    }

    fun pause() {
        val current = session ?: return
        scope.launch { runCatching { current.pauseReceiver() } }
    }

    fun resume() {
        val current = session ?: return
        scope.launch { runCatching { current.resumeReceiver() } }
    }

    fun setVolume(volume: Int) {
        val current = session ?: return
        scope.launch { runCatching { current.setReceiverVolume(volume.coerceIn(0, 100)) } }
    }

    fun status(): String? = session?.failureMessage
}
