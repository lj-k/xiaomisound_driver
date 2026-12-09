package com.radio.xiaomiapp.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.repository.ScheduleTaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 定时任务调度器
 * version: 0.0.1
 */
class ScheduleScheduler(private val context: Context) {

    companion object {
        private const val TAG = "ScheduleScheduler"

        const val ACTION_START_SCHEDULE = "com.radio.xiaomiapp.ACTION_START_SCHEDULE"
        const val ACTION_STOP_SCHEDULE = "com.radio.xiaomiapp.ACTION_STOP_SCHEDULE"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_SOURCE_ID = "extra_source_id"
        const val EXTRA_SPEAKER_ID = "extra_speaker_id"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_STOP_TIME = "extra_stop_time"

        private fun getRequestCode(taskId: Long, isStart: Boolean): Int {
            return (taskId.toInt() shl 1) or if (isStart) 1 else 0
        }
    }

    private val alarmManager: AlarmManager by lazy {
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 为一个任务设置开始和停止闹钟
     */
    fun scheduleTask(task: ScheduleTask) {
        cancelTask(task)

        if (!task.isEnabled) return

        val startTime = calculateNextTime(task.startTime, task.repeatMode, task.customDays)
        val stopTime = calculateNextTime(task.stopTime, task.repeatMode, task.customDays, baseTime = startTime)

        // 设置开始闹钟
        scheduleAlarm(task, true, startTime)

        // 设置停止闹钟（停止时间应在开始时间之后）
        if (stopTime != null && stopTime.after(startTime)) {
            scheduleAlarm(task, false, stopTime)
        }
    }

    /**
     * 取消一个任务的所有闹钟
     */
    fun cancelTask(task: ScheduleTask) {
        val startIntent = createIntent(task, true)
        val stopIntent = createIntent(task, false)

        alarmManager.cancel(createPendingIntent(task.id, true, startIntent))
        alarmManager.cancel(createPendingIntent(task.id, false, stopIntent))
    }

    /**
     * 为所有启用的任务重新调度
     */
    fun rescheduleAll(repository: ScheduleTaskRepository) {
        scope.launch {
            val tasks = repository.getEnabledTasksSync()
            tasks.forEach { task ->
                scheduleTask(task)
            }
        }
    }

    private fun calculateNextTime(
        timeStr: String,
        repeatMode: String,
        customDays: Int,
        baseTime: Calendar? = null
    ): Calendar? {
        try {
            val parts = timeStr.split(":")
            val hour = parts[0].toInt()
            val minute = parts[1].toInt()

            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            when (repeatMode) {
                ScheduleTask.REPEAT_ONCE -> {
                    // 如果时间已过，直接返回null（不设置闹钟）
                    if (!calendar.after(Calendar.getInstance())) {
                        return null
                    }
                }
                ScheduleTask.REPEAT_DAILY -> {
                    // 如果今天已过，设为明天
                    if (!calendar.after(Calendar.getInstance())) {
                        calendar.add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                ScheduleTask.REPEAT_WEEKDAYS -> {
                    // 找到下一个工作日
                    val today = calendar.get(Calendar.DAY_OF_WEEK)
                    val base = baseTime ?: Calendar.getInstance()
                    val startCheck = if (baseTime != null) {
                        // 从基准时间之后找下一个
                        base.add(Calendar.MINUTE, 1)
                        base
                    } else {
                        if (!calendar.after(Calendar.getInstance())) {
                            calendar.add(Calendar.DAY_OF_YEAR, 1)
                        }
                        calendar
                    }
                    findNextWeekday(startCheck)
                    return startCheck
                }
                ScheduleTask.REPEAT_WEEKENDS -> {
                    val base = baseTime ?: Calendar.getInstance()
                    if (baseTime != null) {
                        base.add(Calendar.MINUTE, 1)
                        return findNextWeekend(base)
                    } else {
                        if (!calendar.after(Calendar.getInstance())) {
                            calendar.add(Calendar.DAY_OF_YEAR, 1)
                        }
                        return findNextWeekend(calendar)
                    }
                }
                ScheduleTask.REPEAT_CUSTOM -> {
                    // customDays bitmask: 1=Mon, 2=Tue, 4=Wed, 8=Thu, 16=Fri, 32=Sat, 64=Sun
                    val base = baseTime ?: Calendar.getInstance()
                    val target = if (baseTime != null) {
                        base.add(Calendar.MINUTE, 1)
                        base
                    } else {
                        if (!calendar.after(Calendar.getInstance())) {
                            calendar.add(Calendar.DAY_OF_YEAR, 1)
                        }
                        calendar
                    }
                    return findNextCustomDay(target, customDays)
                }
            }

            return calendar
        } catch (e: Exception) {
            return null
        }
    }

    private fun findNextWeekday(calendar: Calendar): Calendar {
        while (calendar.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
               calendar.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar
    }

    private fun findNextWeekend(calendar: Calendar): Calendar {
        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY &&
               calendar.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar
    }

    private fun findNextCustomDay(calendar: Calendar, customDays: Int): Calendar {
        // Calendar.DAY_OF_WEEK: 1=Sun, 2=Mon, ... 7=Sat
        // customDays bitmask: bit0=Mon, bit1=Tue, ... bit6=Sun
        val dayOfWeekMap = intArrayOf(6, 0, 1, 2, 3, 4, 5) // index=Calendar.DAY_OF_WEEK-1 -> bit index

        for (i in 0 until 7) {
            val dayIndex = calendar.get(Calendar.DAY_OF_WEEK) - 1
            val bitIndex = dayOfWeekMap[dayIndex]
            if ((customDays and (1 shl bitIndex)) != 0) {
                return calendar
            }
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar
    }

    private fun scheduleAlarm(task: ScheduleTask, isStart: Boolean, triggerTime: Calendar?) {
        if (triggerTime == null) return

        val intent = createIntent(task, isStart)
        val pendingIntent = createPendingIntent(task.id, isStart, intent)

        val alarmInfo = AlarmManager.AlarmClockInfo(
            triggerTime.timeInMillis,
            null
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAlarmClock(alarmInfo, pendingIntent)
            } else {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime.timeInMillis,
                    pendingIntent
                )
            }
        } catch (e: SecurityException) {
            // 如果没有SCHEDULE_EXACT_ALARM权限，降级使用setAndAllowWhileIdle
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTime.timeInMillis,
                pendingIntent
            )
        }
    }

    private fun createIntent(task: ScheduleTask, isStart: Boolean): Intent {
        return Intent(context, ScheduleReceiver::class.java).apply {
            action = if (isStart) ACTION_START_SCHEDULE else ACTION_STOP_SCHEDULE
            putExtra(EXTRA_TASK_ID, task.id)
            putExtra(EXTRA_SOURCE_ID, task.sourceId)
            putExtra(EXTRA_SPEAKER_ID, task.speakerId ?: -1)
        }
    }

    private fun createPendingIntent(taskId: Long, isStart: Boolean, intent: Intent): PendingIntent {
        val requestCode = getRequestCode(taskId, isStart)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
