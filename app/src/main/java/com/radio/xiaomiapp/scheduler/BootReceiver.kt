package com.radio.xiaomiapp.scheduler

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.widget.WidgetStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机 / 时间变更 / 应用升级 / 精确闹钟授权变化后恢复定时任务
 * 版本：0.1.2
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        AppLog.i("BootReceiver", "收到广播: $action")
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                val app = context.applicationContext as RadioApplication
                // 接收器返回后进程可能被回收，必须用 goAsync 保持存活直到重排完成
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        if (action == Intent.ACTION_BOOT_COMPLETED) {
                            // 重启后播放已终止，复位桌面小组件状态
                            WidgetStateStore.resetToIdle(context)
                        }
                        app.scheduleScheduler.rescheduleAll()
                    } catch (e: Exception) {
                        AppLog.e("BootReceiver", "恢复定时任务失败", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
