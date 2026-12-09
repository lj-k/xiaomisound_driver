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
 * 开机自启动广播接收器
 * version: 0.0.1
 */
class BootReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as RadioApplication
            val scheduler = ScheduleScheduler(context)

            scope.launch {
                // 重新调度所有启用的定时任务
                scheduler.rescheduleAll(app.scheduleTaskRepository)
            }
        }
    }
}
