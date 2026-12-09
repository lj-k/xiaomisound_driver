package com.radio.xiaomiapp.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.ScheduleTask
import java.util.Calendar

/**
 * 定时任务调度器 —— 基于 [AlarmManager.setAlarmClock]（API 23+）。
 *
 * 优点：在 Doze 模式下也能准点触发，适合闹钟/定时播放场景。
 * 限制：同一系统最多只能有一个 alarm clock；若有多个定时任务，需
 *       每个任务各自触发时都重新调度下一个，形成链式调度。
 */
class ScheduleScheduler(private val context: Context) {

    private val alarmManager: AlarmManager by lazy {
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    // ========================== 调度 / 取消 ==========================

    /** 为一个定时任务的下一次「开始」和「停止」创建闹钟。 */
    fun scheduleTask(task: ScheduleTask) {
        if (!task.isEnabled) {
            cancelTask(task.id)
            return
        }
        scheduleStart(task)
        scheduleStop(task)
    }

    /** 取消一个任务的所有闹钟。 */
    fun cancelTask(taskId: Long) {
        cancelAlarm(taskId, ACTION_START_SCHEDULE)
        cancelAlarm(taskId, ACTION_STOP_SCHEDULE)
    }

    /** 开机时重挂所有启用中的任务。 */
    suspend fun rescheduleAll(application: RadioApplication) {
        val enabled = application.scheduleTaskRepository.getEnabledTasksSync()
        enabled.forEach { scheduleTask(it) }
        Log.i(TAG, "rescheduled ${enabled.size} tasks")
    }

    /** 手动触发下一次开始/停止（通常由 ScheduleReceiver 调用来保持链式调度）。 */
    fun reschedule(task: ScheduleTask) {
        scheduleTask(task)
    }

    // ========================== 内部 ==========================

    private fun scheduleStart(task: ScheduleTask) {
        val trigger = calculateNextTime(task.startTime, task.repeatMode, task.customDays) ?: return
        val pi = buildPendingIntent(task.id, ACTION_START_SCHEDULE, triggerActionCode(task.id, ACTION_START_SCHEDULE))
        setAlarmClock(pi, trigger)
    }

    private fun scheduleStop(task: ScheduleTask) {
        val trigger = calculateNextTime(task.stopTime, task.repeatMode, task.customDays) ?: return
        val pi = buildPendingIntent(task.id, ACTION_STOP_SCHEDULE, triggerActionCode(task.id, ACTION_STOP_SCHEDULE))
        setAlarmClock(pi, trigger)
    }

    private fun cancelAlarm(taskId: Long, action: String) {
        val pi = buildPendingIntent(taskId, action, triggerActionCode(taskId, action))
        runCatching { alarmManager.cancel(pi) }
    }

    private fun buildPendingIntent(taskId: Long, action: String, code: Int): PendingIntent {
        val intent = Intent(context, android.content.BroadcastReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_TASK_ACTION, action)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, code, intent, flags)
    }

    private fun setAlarmClock(pi: PendingIntent, trigger: Calendar) {
        val info = AlarmManager.AlarmClockInfo(trigger.timeInMillis, pi)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAlarmClock(info, pi)
        } else {
            alarmManager.set(AlarmManager.RTC_WAKEUP, trigger.timeInMillis, pi)
        }
        Log.d(TAG, "scheduled ${pi} at ${trigger.time}")
    }

    // ========================== 时间计算 ==========================

    /**
     * 根据任务的重复模式，计算下一次触发时间。
     * 若无法计算（例如 ONCE 已经过去），返回 null。
     */
    fun calculateNextTime(
        timeStr: String,
        repeatMode: String,
        customDays: Int = 0,
        baseTime: Calendar = Calendar.getInstance(),
        now: Long = System.currentTimeMillis()
    ): Calendar? {
        val (h, m) = parseTime(timeStr) ?: return null

        val cal = baseTime.clone() as Calendar
        cal.set(Calendar.HOUR_OF_DAY, h)
        cal.set(Calendar.MINUTE, m)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        when (repeatMode) {
            ScheduleTask.REPEAT_ONCE -> {
                if (cal.timeInMillis <= now) return null // 只触发一次且已过期
                return cal
            }
            ScheduleTask.REPEAT_DAILY -> {
                if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
                return cal
            }
            ScheduleTask.REPEAT_WEEKDAYS -> {
                return findNextDay(cal, listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY), now)
            }
            ScheduleTask.REPEAT_WEEKENDS -> {
                return findNextDay(cal, listOf(Calendar.SATURDAY, Calendar.SUNDAY), now)
            }
            ScheduleTask.REPEAT_CUSTOM -> {
                if (customDays == 0) return null
                val dayList = decodeCustomDays(customDays)
                return findNextDay(cal, dayList, now)
            }
            else -> return null
        }
    }

    private fun findNextDay(start: Calendar, targetDays: List<Int>, now: Long): Calendar {
        val cal = start.clone() as Calendar
        for (i in 0..8) {
            if (i > 0) cal.add(Calendar.DAY_OF_YEAR, 1)
            if (cal.get(Calendar.DAY_OF_WEEK) in targetDays && cal.timeInMillis > now) {
                return cal
            }
        }
        return cal
    }

    private fun parseTime(timeStr: String): Pair<Int, Int>? {
        val parts = timeStr.split(":")
        if (parts.size != 2) return null
        val (h, m) = runCatching { parts[0].trim().toInt() to parts[1].trim().toInt() }.getOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }

    /**
     * 自定义星期位掩码解码：
     * bit1=周一(Calendar.MONDAY=2), bit2=周二, ... bit7=周日(Calendar.SUNDAY=1)
     * 这里 bit 位置 0..6 映射 Calendar.DAY_OF_WEEK 的 2..1。
     */
    private fun decodeCustomDays(mask: Int): List<Int> {
        val days = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        return days.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }
    }

    private fun triggerActionCode(taskId: Long, action: String): Int =
        (taskId.toInt() * 31 + action.hashCode())

    companion object {
        private const val TAG = "ScheduleScheduler"

        const val ACTION_START_SCHEDULE = "com.radio.xiaomiapp.action.START_SCHEDULE"
        const val ACTION_STOP_SCHEDULE = "com.radio.xiaomiapp.action.STOP_SCHEDULE"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_ACTION = "extra_task_action"
    }
}
