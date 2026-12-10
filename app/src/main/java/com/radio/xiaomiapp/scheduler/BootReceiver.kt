package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog

/**
 * 开机 / 时间变更 / 应用升级后恢复定时任务
 * 版本：0.1.0
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        AppLog.i("BootReceiver", "收到广播: $action")
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val app = context.applicationContext as RadioApplication
                app.scheduleScheduler.rescheduleAllAsync()
            }
        }
    }
}
