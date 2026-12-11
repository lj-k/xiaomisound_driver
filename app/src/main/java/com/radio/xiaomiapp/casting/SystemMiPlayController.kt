package com.radio.xiaomiapp.casting

import android.content.Context
import com.radio.xiaomiapp.core.log.AppLog

/**
 * 系统小米妙播入口：通过 HyperOS 系统内置的 MiplayAudioManager 打开设备选择器。
 * 官方 SDK 需要开发者平台权限；未授权时 openRoutePicker 返回 -2。
 * 版本：0.1.6
 */
object SystemMiPlayController {

    private const val TAG = "SystemMiPlay"
    private const val CLASS_NAME = "com.mi.milink.miplay.MiplayAudioManager"

    sealed interface Result {
        data object Success : Result
        data object Unsupported : Result
        data object NoPermission : Result
        data class Error(val message: String) : Result
    }

    fun open(context: Context): Result = runCatching {
        val cls = Class.forName(CLASS_NAME)
        val supported = cls.getMethod("supportMiPlay", Context::class.java)
            .invoke(null, context) as? Boolean ?: false
        if (!supported) return Result.Unsupported

        val manager = cls.getConstructor(Context::class.java, String::class.java)
            .newInstance(context, "xiaomiradio")
        val code = cls.getMethod("openRoutePicker").invoke(manager) as? Int ?: -1
        runCatching { cls.getMethod("release").invoke(manager) }
        when (code) {
            0 -> Result.Success
            -1 -> Result.Unsupported
            -2 -> Result.NoPermission
            else -> Result.Error("妙播选择器返回 $code")
        }
    }.onFailure {
        AppLog.w(TAG, "打开系统妙播失败: ${it.message}")
    }.getOrElse { Result.Error(it.message ?: "系统妙播不可用") }
}
