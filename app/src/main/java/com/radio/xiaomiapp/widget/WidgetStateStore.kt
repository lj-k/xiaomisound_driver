package com.radio.xiaomiapp.widget

import android.content.Context
import com.radio.xiaomiapp.player.PlayerStateHolder

/**
 * 小组件状态快照（跨进程/进程重建可用）
 * 版本：0.1.0
 */
object WidgetStateStore {

    private const val PREFS = "widget_state"

    data class Snapshot(
        val stationId: Long = -1,
        val stationName: String = "",
        val deviceName: String = "",
        val status: String = "IDLE",
        val volume: Int = 50
    )

    fun save(context: Context, state: PlayerStateHolder.State) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("stationId", state.stationId)
            .putString("stationName", state.stationName)
            .putString("deviceName", state.deviceName)
            .putString("status", state.status.name)
            .putInt("volume", state.volume)
            .apply()
    }

    fun read(context: Context): Snapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Snapshot(
            stationId = prefs.getLong("stationId", -1),
            stationName = prefs.getString("stationName", "").orEmpty(),
            deviceName = prefs.getString("deviceName", "").orEmpty(),
            status = prefs.getString("status", "IDLE").orEmpty(),
            volume = prefs.getInt("volume", 50)
        )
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
