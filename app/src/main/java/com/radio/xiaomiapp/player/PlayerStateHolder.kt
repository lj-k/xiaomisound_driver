package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放状态持有者：Service 写入，UI/小组件读取
 * 0.3.0：增加多输出设备状态，支持矩阵播放。
 * 版本：0.3.1
 */
object PlayerStateHolder {

    enum class Status { IDLE, CONNECTING, BUFFERING, PLAYING, PAUSED, ERROR }

    enum class Mode { LOCAL, SPEAKER, MIPLAY, MULTI }

    /** 单个输出设备的播放状态（deviceId=-1 表示手机本地） */
    data class OutputState(
        val deviceId: Long,
        val deviceName: String,
        val mode: Mode,
        val channels: ChannelMode = ChannelMode.STEREO,
        val localRoute: LocalRoute = LocalRoute.SPEAKER
    )

    data class State(
        val stationId: Long = -1,
        val stationName: String = "",
        val stationSubtitle: String = "",
        val deviceId: Long = -1,
        val deviceName: String = "",
        val mode: Mode = Mode.LOCAL,
        val status: Status = Status.IDLE,
        val volume: Int = 50,
        val outputs: List<OutputState> = emptyList(),
        val error: String? = null,
        val updatedAt: Long = System.currentTimeMillis()
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun update(transform: (State) -> State) {
        _state.value = transform(_state.value).copy(updatedAt = System.currentTimeMillis())
    }

    fun reset() {
        _state.value = State()
    }
}
