package com.radio.xiaomiapp.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放状态持有者：Service 写入，UI/小组件读取
 * 版本：0.1.7
 */
object PlayerStateHolder {

    enum class Status { IDLE, CONNECTING, BUFFERING, PLAYING, PAUSED, ERROR }

    enum class Mode { LOCAL, SPEAKER, MIPLAY }

    data class State(
        val stationId: Long = -1,
        val stationName: String = "",
        val stationSubtitle: String = "",
        val deviceId: Long = -1,
        val deviceName: String = "",
        val mode: Mode = Mode.LOCAL,
        val status: Status = Status.IDLE,
        val volume: Int = 50,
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
