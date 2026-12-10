package com.radio.xiaomiapp.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.repository.ScheduleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时任务调度器（精确闹钟 + 降级）
 * 版本：0.1.0
 */
class ScheduleScheduler(
    private val context: Context,
    private val repository: ScheduleRepository
) {

    companion object {
        private const val TAG = "ScheduleScheduler"
        const val ACTION_PREPARE = "com.radio.xiaomiapp.action.SCHEDULE_PREPARE"
        const val ACTION_START = "com.radio.xiaomiapp.action.SCHEDULE_START"
        const val ACTION_STOP = "com.radio.xiaomiapp.action.SCHEDULE_STOP"
        const val EXTRA_TASK_ID = "task_id"
        const val PRELOAD_LEAD_MS = 2 * 60 * 1000L

        fun startRequestCode(taskId: Long): Int = (taskId * 2).toInt()
        fun stopRequestCode(taskId: Long): Int = (taskId * 2 + 1).toInt()
        fun prepareRequestCode(taskId: Long): Int = 1_000_000 + taskId.toInt()
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /** 任务保存/启用后调用：设置下一次开始与对应停止 */
    fun schedule(task: ScheduleTask) {
        cancel(task)
        if (!task.isEnabled) return
        val nextStart = TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays)
        if (nextStart == null) {
            AppLog.w(TAG, "任务 ${task.id} 无下一次触发时间")
            return
        }
        setStartAlarm(task, nextStart)
        val stop = TimeUtils.stopAfter(nextStart, task.stopTime)
        if (stop != null) setStopAlarm(task, stop)
        setPreloadAlarm(task, nextStart - PRELOAD_LEAD_MS)
        AppLog.i(TAG, "已排程任务 ${task.id} 开始=${TimeUtils.formatDateTime(nextStart)}（提前2分钟预缓冲）")
    }

    fun cancel(task: ScheduleTask) {
        alarmManager.cancel(startPendingIntent(task.id))
        alarmManager.cancel(stopPendingIntent(task.id))
        alarmManager.cancel(preparePendingIntent(task.id))
    }

    /** 触发开始后：设置本次停止（幂等）并安排下一次开始/预缓冲 */
    fun onStartFired(task: ScheduleTask) {
        val now = System.currentTimeMillis()
        val stop = TimeUtils.stopAfter(now, task.stopTime)
        if (stop != null) setStopAlarm(task, stop)
        if (task.repeatMode != ScheduleTask.REPEAT_ONCE) {
            val next = TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays, now + 1000)
            if (next != null) {
                setStartAlarm(task, next)
                setPreloadAlarm(task, next - PRELOAD_LEAD_MS)
            }
        }
        AppLog.i(TAG, "任务 ${task.id} 已触发")
    }

    fun rescheduleAllAsync() {
        scope.launch {
            runCatching {
                val tasks = repository.getEnabled()
                tasks.forEach { schedule(it) }
                AppLog.i(TAG, "已恢复 ${tasks.size} 个定时任务")
            }.onFailure { AppLog.e(TAG, "恢复定时任务失败", it) }
        }
    }

    private fun setStartAlarm(task: ScheduleTask, triggerAt: Long) {
        val pending = startPendingIntent(task.id)
        setAlarm(pending, triggerAt, "开始")
    }

    private fun setStopAlarm(task: ScheduleTask, triggerAt: Long) {
        val pending = stopPendingIntent(task.id)
        setAlarm(pending, triggerAt, "停止")
    }

    private fun setPreloadAlarm(task: ScheduleTask, triggerAt: Long) {
        if (triggerAt <= System.currentTimeMillis()) return
        setAlarm(preparePendingIntent(task.id), triggerAt, "预缓冲")
    }

    private fun setAlarm(pending: PendingIntent, triggerAt: Long, label: String) {
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                AppLog.w(TAG, "无精确闹钟权限，$label 使用非精确闹钟（degraded=true）")
            }
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            AppLog.w(TAG, "精确闹钟被拒绝，$label 降级（degraded=true）", e)
        }
    }

    private fun startPendingIntent(taskId: Long): PendingIntent {
        val intent = Intent(context, ScheduleReceiver::class.java).apply {
            action = ACTION_START
            data = android.net.Uri.parse("xiaomiradio://schedule/start/$taskId")
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            startRequestCode(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopPendingIntent(taskId: Long): PendingIntent {
        val intent = Intent(context, ScheduleReceiver::class.java).apply {
            action = ACTION_STOP
            data = android.net.Uri.parse("xiaomiradio://schedule/stop/$taskId")
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            stopRequestCode(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun preparePendingIntent(taskId: Long): PendingIntent {
        val intent = Intent(context, ScheduleReceiver::class.java).apply {
            action = ACTION_PREPARE
            data = android.net.Uri.parse("xiaomiradio://schedule/prepare/$taskId")
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            prepareRequestCode(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
