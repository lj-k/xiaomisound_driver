package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 记住用户上一次明确选择的输出设备与声道，避免选“手机本地”后又被投到默认音箱。
 * 版本：0.3.0
 */
object PlaybackOutputPrefs {

    private const val PREFS = "playback_output"
    private const val KEY_DEVICE = "last_device_id"
    private const val KEY_OUTPUTS = "last_outputs"

    /** 从未选择过输出设备 */
    const val UNSET = Long.MIN_VALUE

    fun setOutputs(context: Context, targets: List<OutputTarget>) {
        val normalized = targets.distinctBy { it.deviceId }.take(OutputTarget.MAX_OUTPUTS)
        val firstRemote = normalized.firstOrNull { it.deviceId != null }?.deviceId
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_OUTPUTS, OutputTarget.encode(normalized))
            .putLong(KEY_DEVICE, firstRemote ?: -1L)
            .apply()
    }

    fun lastOutputs(context: Context): List<OutputTarget> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = OutputTarget.decode(prefs.getString(KEY_OUTPUTS, null))
        if (saved.isNotEmpty()) return saved
        // 兼容 0.2.x 只保存单设备
        return when (val id = prefs.getLong(KEY_DEVICE, UNSET)) {
            UNSET -> emptyList()
            -1L -> OutputTarget.single(null)
            else -> OutputTarget.single(id)
        }
    }

    /** 兼容旧调用：单设备选择会覆盖多设备配置 */
    fun setDeviceId(context: Context, deviceId: Long?) {
        setOutputs(context, OutputTarget.single(deviceId))
    }

    fun lastDeviceId(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DEVICE, UNSET)
}
