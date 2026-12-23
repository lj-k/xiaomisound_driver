package com.radio.xiaomiapp.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放行为设置（目前只有“矩阵播放”开关）。
 *
 * 矩阵开启：保持原有行为，可同时向多个设备输出。
 * 矩阵关闭：进入单设备直出模式，只使用选择列表里的第一个设备，
 * 妙播只尝试一次，失败时自动回退手机扬声器，便于定位“没有声音”。
 * 版本：0.01
 */
object PlaybackSettings {

    private const val PREFS = "playback_settings"
    private const val KEY_MATRIX_ENABLED = "matrix_enabled"

    private val _matrixEnabled = MutableStateFlow(true)

    /** 矩阵播放开关；默认开启，保持旧行为 */
    val matrixEnabled: StateFlow<Boolean> = _matrixEnabled.asStateFlow()

    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        _matrixEnabled.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_MATRIX_ENABLED, true)
    }

    fun isMatrixEnabled(context: Context): Boolean {
        ensureLoaded(context)
        return _matrixEnabled.value
    }

    @Synchronized
    fun setMatrixEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_MATRIX_ENABLED, enabled)
            .apply()
        loaded = true
        _matrixEnabled.value = enabled
    }
}
