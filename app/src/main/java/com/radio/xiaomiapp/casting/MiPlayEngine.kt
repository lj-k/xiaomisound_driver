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
 * 0.3.0：一次会话可携带多个音箱，每个音箱独立声道路由，实现矩阵播放。
 * 版本：0.3.0
 */
class MiPlayEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: MiPlayCastSession? = null

    suspend fun start(
        devices: List<Pair<CastDevice, AudioChannelRoute>>,
        report: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        stop()
        if (devices.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("没有妙播设备"))
        }
        val renderers = runCatching {
            devices.map { (device, _) ->
                val host = device.host
                require(!host.isNullOrBlank()) { "MiPlay 设备缺少 IP" }
                DlnaRenderer(
                    id = device.id,
                    name = device.name,
                    descriptionUrl = "miplay://$host",
                    host = host,
                    avTransportControlUrl = "",
                    renderingControlUrl = null,
                    connectionManagerControlUrl = null
                )
            }
        }.getOrElse { return@withContext Result.failure(it) }
        val created = MiPlayCastSession(
            context = context,
            renderers = renderers,
            projection = null,
            onProjectionStopped = {},
            channelRoutes = devices.map { it.second },
            playbackDelayMicroseconds = 1_000_000,
            rootCapture = true,
            report = report
        )
        session = created
        runCatching { created.start() }
    }

    /** 兼容单设备调用 */
    suspend fun start(
        device: CastDevice,
        report: (String) -> Unit
    ): Result<Unit> = start(listOf(device to AudioChannelRoute.Stereo), report)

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
