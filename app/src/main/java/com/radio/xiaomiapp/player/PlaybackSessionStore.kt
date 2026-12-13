package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 上次播放会话：电台、输出设备、音量与状态，用于下次打开 App 时恢复。
 * 版本：0.01
 */
object PlaybackSessionStore {

    private const val PREFS = "playback_session"
    private const val KEY_STATION_ID = "station_id"
    private const val KEY_STATION_NAME = "station_name"
    private const val KEY_SUBTITLE = "subtitle"
    private const val KEY_OUTPUTS = "outputs_spec"
    private const val KEY_VOLUME = "volume"
    private const val KEY_STATUS = "status"

    data class Snapshot(
        val stationId: Long = -1,
        val stationName: String = "",
        val stationSubtitle: String = "",
        val outputsSpec: String = "",
        val volume: Int = 50,
        val status: String = "IDLE"
    )

    fun save(context: Context, state: PlayerStateHolder.State) {
        if (state.stationId <= 0) return
        val outputs = state.outputs.map {
            OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_STATION_ID, state.stationId)
            .putString(KEY_STATION_NAME, state.stationName)
            .putString(KEY_SUBTITLE, state.stationSubtitle)
            .putString(KEY_OUTPUTS, OutputTarget.encode(outputs))
            .putInt(KEY_VOLUME, state.volume)
            .putString(KEY_STATUS, state.status.name)
            .apply()
    }

    /** 空闲状态下修改输出选择：只更新输出与音量，保留上次电台 */
    fun updateOutputs(context: Context, outputs: List<OutputTarget>, volume: Int? = null) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_STATION_ID, -1) <= 0) return
        val edit = prefs.edit().putString(KEY_OUTPUTS, OutputTarget.encode(outputs))
        if (volume != null) edit.putInt(KEY_VOLUME, volume)
        edit.apply()
    }

    fun read(context: Context): Snapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Snapshot(
            stationId = prefs.getLong(KEY_STATION_ID, -1),
            stationName = prefs.getString(KEY_STATION_NAME, "").orEmpty(),
            stationSubtitle = prefs.getString(KEY_SUBTITLE, "").orEmpty(),
            outputsSpec = prefs.getString(KEY_OUTPUTS, "").orEmpty(),
            volume = prefs.getInt(KEY_VOLUME, 50),
            status = prefs.getString(KEY_STATUS, "IDLE").orEmpty()
        )
    }
}
