package com.radio.xiaomiapp.core.util

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

/**
 * 设备环境快照：用于判断“定时不触发 / 播放无声”是否由系统限制引起。
 * 记录电量优化白名单、精确闹钟、屏幕状态、网络类型与电量。
 * 版本：0.01
 */
object DeviceDiagnostics {

    /** 单行快照，直接拼进日志正文 */
    fun snapshot(context: Context): String = buildString {
        append("电量优化豁免=").append(if (isIgnoringBatteryOptimizations(context)) "是" else "否")
        append(" 精确闹钟=").append(if (canScheduleExactAlarms(context)) "是" else "否")
        append(" 屏幕=").append(if (isScreenInteractive(context)) "亮" else "灭")
        append(" 网络=").append(networkLabel(context))
        append(" ").append(batteryLabel(context))
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun canScheduleExactAlarms(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) true
        else (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
    }.getOrDefault(false)

    fun isScreenInteractive(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    }.getOrDefault(false)

    fun networkLabel(context: Context): String = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            capabilities == null -> "无"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动网络"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "有线"
            else -> "其他"
        }
    }.getOrDefault("未知")

    fun batteryLabel(context: Context): String = runCatching {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val state = status?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING ||
            state == BatteryManager.BATTERY_STATUS_FULL
        "电量=${percent}% 充电=$charging"
    }.getOrDefault("电量=未知")
}
