package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.radio.xiaomiapp.RadioApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机自启动广播接收器 —— 恢复所有已启用定时任务的 AlarmManager 闹钟。
 */
class BootReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.LOCKED_BOOT_COMPLETED") return

        val pending = goAsync()
        val app = RadioApplication.getInstance(context)
        scope.launch {
            runCatching { app.scheduleScheduler.rescheduleAll(app) }
            pending.finish()
        }
    }
}
