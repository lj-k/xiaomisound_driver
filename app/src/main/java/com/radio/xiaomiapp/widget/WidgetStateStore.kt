package com.radio.xiaomiapp.widget

import android.content.Context
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.player.PlayerStateHolder

/**
 * 小组件状态快照（跨进程/进程重建可用）
 * 版本：0.3.1
 */
object WidgetStateStore {

    private const val PREFS = "widget_state"

    data class Snapshot(
        val stationId: Long = -1,
        val stationName: String = "",
        val deviceId: Long = -1,
        val deviceName: String = "",
        val status: String = "IDLE",
        val volume: Int = 50,
        val outputsSpec: String = ""
    )

    fun save(context: Context, state: PlayerStateHolder.State) {
        val outputs = state.outputs.map {
            OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("stationId", state.stationId)
            .putString("stationName", state.stationName)
            .putLong("deviceId", state.deviceId)
            .putString("deviceName", state.deviceName)
            .putString("status", state.status.name)
            .putInt("volume", state.volume)
            .putString("outputsSpec", OutputTarget.encode(outputs))
            .apply()
    }

    fun read(context: Context): Snapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Snapshot(
            stationId = prefs.getLong("stationId", -1),
            stationName = prefs.getString("stationName", "").orEmpty(),
            deviceId = prefs.getLong("deviceId", -1),
            deviceName = prefs.getString("deviceName", "").orEmpty(),
            status = prefs.getString("status", "IDLE").orEmpty(),
            volume = prefs.getInt("volume", 50),
            outputsSpec = prefs.getString("outputsSpec", "").orEmpty()
        )
    }

    /** 重启/服务销毁后把状态复位为空闲，避免桌面显示“播放中” */
    fun resetToIdle(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString("status", "IDLE").putString("deviceName", "").apply()
    }

    fun statusText(status: String): String = when (status) {
        "PLAYING" -> "播放中"
        "BUFFERING" -> "缓冲中"
        "CONNECTING" -> "连接中"
        "PAUSED" -> "已暂停"
        "ERROR" -> "播放失败"
        else -> "未播放"
    }
}
