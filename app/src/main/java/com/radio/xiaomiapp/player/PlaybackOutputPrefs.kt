package com.radio.xiaomiapp.player

import android.content.Context

/**
 * 记住用户上一次明确选择的输出设备（-1 表示手机本地），
 * 避免用户选了“手机本地”后再次点台又被投到默认音箱。
 * 版本：0.1.2
 */
object PlaybackOutputPrefs {

    private const val PREFS = "playback_output"
    private const val KEY_DEVICE = "last_device_id"

    /** 从未选择过输出设备 */
    const val UNSET = Long.MIN_VALUE

    fun setDeviceId(context: Context, deviceId: Long?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_DEVICE, deviceId ?: -1L)
            .apply()
    }

    fun lastDeviceId(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DEVICE, UNSET)
}
