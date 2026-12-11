package com.radio.xiaomiapp.casting

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.radio.xiaomiapp.core.log.AppLog

/**
 * 蓝牙输出：打开系统蓝牙设置，由系统把本机音频路由到已配对音箱。
 * 版本：0.1.6
 */
object BluetoothCastController {

    private const val TAG = "BluetoothCast"

    fun openSettings(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.onFailure {
        AppLog.w(TAG, "打开蓝牙设置失败: ${it.message}")
    }.getOrDefault(false)
}
