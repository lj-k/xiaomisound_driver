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
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.player.PlayerStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时任务调度器（精确闹钟 + 降级 + 预缓冲）
 * 版本：0.1.5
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

        private const val PREFS = "schedule_state"
        private const val KEY_NEXT_START = "next_start_"
        private const val KEY_ACTIVE_STOP = "active_stop_"
        private const val KEY_PRELOAD_TASK = "preload_task"
        private const val KEY_PRELOAD_STATION = "preload_station"
        private const val KEY_PRELOAD_VOLUME = "preload_prev_volume"

        fun startRequestCode(taskId: Long): Int = (taskId * 2).toInt()
        fun stopRequestCode(taskId: Long): Int = (taskId * 2 + 1).toInt()
        fun prepareRequestCode(taskId: Long): Int = 1_000_000 + taskId.toInt()
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /** 任务保存/启用后调用：设置下一次开始与对应停止 */
    fun schedule(task: ScheduleTask) {
        if (!task.isEnabled) {
            cancel(task)
            return
        }
        // 只清理闹钟，不清除“正在播放”的停止点，避免编辑任务导致播完不停
        cancelAlarms(task.id)

        val nextStart = TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays)
        if (nextStart == null) {
            AppLog.w(TAG, "任务 ${task.id} 无下一次触发时间（仅一次且已过期）")
            prefs.edit().remove(keyNextStart(task.id)).apply()
            scope.launch {
                runCatching {
                    repository.setEnabled(task.id, false)
                    repository.setLastResult(task.id, "已过期：未触发")
                }
            }
            return
        }
        // 如果本任务正处于本轮播放区间，保留原停止闹钟
        val activeStop = prefs.getLong(keyActiveStop(task.id), 0L)
        if (activeStop > System.currentTimeMillis()) {
            setStopAlarm(task, activeStop)
        } else {
            prefs.edit().remove(keyActiveStop(task.id)).apply()
            TimeUtils.stopAfter(nextStart, task.stopTime)?.let { setStopAlarm(task, it) }
        }
        setStartAlarm(task, nextStart)
        if (task.preloadMinutes > 0) {
            setPreloadAlarm(task, nextStart - task.preloadMinutes * 60_000L)
        }
        prefs.edit().putLong(keyNextStart(task.id), nextStart).apply()
        AppLog.i(
            TAG,
            "已排程任务 ${task.id} 开始=${TimeUtils.formatDateTime(nextStart)}（预缓冲 ${task.preloadMinutes} 分钟）"
        )
    }

    fun cancel(task: ScheduleTask) {
        cancelAlarms(task.id)
        stopPreloadIfTask(task.id)
        // 任务被禁用/删除时，如果它正在播放，同步停止，避免“停不下来”
        val activeStop = prefs.getLong(keyActiveStop(task.id), 0L)
        if (activeStop > System.currentTimeMillis() &&
            PlayerStateHolder.state.value.stationId == task.sourceId
        ) {
            PlaybackService.stop(context)
        }
        prefs.edit()
            .remove(keyNextStart(task.id))
            .remove(keyActiveStop(task.id))
            .apply()
    }

    private fun cancelAlarms(taskId: Long) {
        alarmManager.cancel(startPendingIntent(taskId))
        alarmManager.cancel(stopPendingIntent(taskId))
        alarmManager.cancel(preparePendingIntent(taskId))
    }

    /**
     * 触发开始后：设置本次停止（按计划开始时间计算，迟到触发也不会顺延到次日），
     * 并安排下一次开始/预缓冲。返回 false 表示已错过停止时间，不应播放。
     */
    fun onStartFired(task: ScheduleTask): Boolean {
        val now = System.currentTimeMillis()
        val plannedStart = prefs.getLong(keyNextStart(task.id), 0L).takeIf { it > 0 } ?: now
        prefs.edit().remove(keyNextStart(task.id)).apply()

        val stop = TimeUtils.stopAfter(plannedStart, task.stopTime)
        if (stop == null || stop <= now) {
            AppLog.w(TAG, "任务 ${task.id} 迟到触发且已超过停止时间，跳过本次播放")
            prefs.edit().remove(keyActiveStop(task.id)).apply()
            scope.launch {
                runCatching {
                    repository.setLastResult(task.id, "已错过：超过停止时间")
                    if (task.repeatMode == ScheduleTask.REPEAT_ONCE) {
                        repository.setEnabled(task.id, false)
                    }
                }
            }
            scheduleNext(task, now)
            return false
        }

        setStopAlarm(task, stop)
        prefs.edit().putLong(keyActiveStop(task.id), stop).apply()
        scheduleNext(task, now)
        AppLog.i(TAG, "任务 ${task.id} 已触发，停止=${TimeUtils.formatDateTime(stop)}")
        return true
    }

    /** 停止闹钟触发后清理本轮状态 */
    fun onStopFired(taskId: Long) {
        prefs.edit().remove(keyActiveStop(taskId)).apply()
    }

    private fun scheduleNext(task: ScheduleTask, fromMillis: Long) {
        if (task.repeatMode == ScheduleTask.REPEAT_ONCE) return
        val next = TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays, fromMillis + 1000)
        if (next != null) {
            setStartAlarm(task, next)
            if (task.preloadMinutes > 0) {
                setPreloadAlarm(task, next - task.preloadMinutes * 60_000L)
            }
            prefs.edit().putLong(keyNextStart(task.id), next).apply()
        }
    }

    /** 记录预缓冲任务，便于任务被禁用/删除时恢复 */
    fun markPreload(taskId: Long, stationId: Long, previousVolume: Int) {
        prefs.edit()
            .putLong(KEY_PRELOAD_TASK, taskId)
            .putLong(KEY_PRELOAD_STATION, stationId)
            .putInt(KEY_PRELOAD_VOLUME, previousVolume)
            .apply()
    }

    fun clearPreload(taskId: Long) {
        if (prefs.getLong(KEY_PRELOAD_TASK, -1L) != taskId) return
        prefs.edit()
            .remove(KEY_PRELOAD_TASK)
            .remove(KEY_PRELOAD_STATION)
            .remove(KEY_PRELOAD_VOLUME)
            .apply()
    }

    /** 若该任务的预缓冲仍在占用播放器，则停止并恢复音量 */
    fun stopPreloadIfTask(taskId: Long) {
        if (prefs.getLong(KEY_PRELOAD_TASK, -1L) != taskId) return
        val stationId = prefs.getLong(KEY_PRELOAD_STATION, -1L)
        val previousVolume = prefs.getInt(KEY_PRELOAD_VOLUME, 50)
        if (stationId > 0 && PlayerStateHolder.state.value.stationId == stationId) {
            PlaybackService.stop(context)
            PlayerStateHolder.update { it.copy(volume = previousVolume) }
            AppLog.i(TAG, "已撤销任务 $taskId 的预缓冲并恢复音量")
        }
        clearPreload(taskId)
    }

    /** 挂起版本，供 goAsync 接收器使用 */
    suspend fun rescheduleAll() {
        val tasks = repository.getEnabled()
        tasks.forEach { schedule(it) }
        AppLog.i(TAG, "已恢复 ${tasks.size} 个定时任务")
    }

    fun rescheduleAllAsync() {
        scope.launch {
            runCatching { rescheduleAll() }
                .onFailure { AppLog.e(TAG, "恢复定时任务失败", it) }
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
                // setAlarmClock 在 Doze/后台限制下更可靠，并为 Android 12+ 闹钟广播
                // 提供启动前台服务的豁免，适合定时收音机场景
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAt, null),
                    pending
                )
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                AppLog.w(TAG, "无精确闹钟权限，$label 使用非精确闹钟（degraded=true）")
            }
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            AppLog.w(TAG, "精确闹钟被拒绝，$label 降级（degraded=true）", e)
        }
    }

    private fun keyNextStart(taskId: Long): String = KEY_NEXT_START + taskId

    private fun keyActiveStop(taskId: Long): String = KEY_ACTIVE_STOP + taskId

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
