package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.player.PlayerStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时任务触发接收器
 * 版本：0.1.0
 */
class ScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ScheduleScheduler.ACTION_PREPARE &&
            action != ScheduleScheduler.ACTION_START &&
            action != ScheduleScheduler.ACTION_STOP
        ) return
        val taskId = intent.getLongExtra(ScheduleScheduler.EXTRA_TASK_ID, -1)
        if (taskId <= 0) return

        val pending = goAsync()
        val app = context.applicationContext as RadioApplication
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ScheduleScheduler.ACTION_PREPARE -> handlePrepare(context, app, taskId)
                    ScheduleScheduler.ACTION_START -> handleStart(context, app, taskId)
                    ScheduleScheduler.ACTION_STOP -> handleStop(context, app, taskId)
                }
            } catch (e: Exception) {
                AppLog.e("ScheduleReceiver", "处理定时任务失败 id=$taskId", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** 开始前 2 分钟：以音量 0 启动拉流/预缓冲，到点再恢复音量 */
    private suspend fun handlePrepare(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId) ?: return
        if (!task.isEnabled) return
        val station = app.stationRepository.getById(task.sourceId) ?: return
        acquireWakeLock(context)
        PlaybackService.play(context, station.id, task.speakerId, 0)
        app.scheduleRepository.setLastResult(taskId, "预缓冲：${station.name}")
        AppLog.i("ScheduleReceiver", "任务 $taskId 开始预缓冲 ${station.name}")
    }

    private suspend fun handleStart(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId) ?: run {
            AppLog.w("ScheduleReceiver", "任务 $taskId 不存在")
            return
        }
        if (!task.isEnabled) {
            AppLog.i("ScheduleReceiver", "任务 $taskId 已禁用，跳过")
            return
        }
        val station = app.stationRepository.getById(task.sourceId)
        if (station == null) {
            app.scheduleRepository.setLastResult(taskId, "失败：电台已删除")
            AppLog.w("ScheduleReceiver", "任务 $taskId 的电台不存在")
            return
        }

        acquireWakeLock(context)
        app.scheduleScheduler.onStartFired(task)
        val state = PlayerStateHolder.state.value
        val prepared = state.stationId == station.id &&
            state.status != PlayerStateHolder.Status.IDLE &&
            state.status != PlayerStateHolder.Status.ERROR
        if (prepared) {
            PlaybackService.setVolume(context, task.volume)
            if (state.status == PlayerStateHolder.Status.PAUSED) {
                PlaybackService.resume(context)
            }
            app.scheduleRepository.setLastResult(taskId, "已触发（预缓冲）：${station.name}")
            AppLog.i("ScheduleReceiver", "任务 $taskId 复用预缓冲并恢复音量 ${station.name}")
        } else {
            PlaybackService.play(context, station.id, task.speakerId, task.volume)
            app.scheduleRepository.setLastResult(taskId, "已触发：${station.name}")
            AppLog.i("ScheduleReceiver", "任务 $taskId 触发播放 ${station.name}")
        }
    }

    private suspend fun handleStop(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId)
        PlaybackService.stop(context)
        if (task != null) {
            app.scheduleRepository.setLastResult(taskId, "已停止")
            if (task.repeatMode == ScheduleTask.REPEAT_ONCE) {
                app.scheduleRepository.setEnabled(taskId, false)
            }
        }
        AppLog.i("ScheduleReceiver", "任务 $taskId 停止播放")
    }

    private fun acquireWakeLock(context: Context) {
        runCatching {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "XiaomiRadio:schedule").apply {
                setReferenceCounted(false)
                acquire(30_000)
            }
        }
    }
}
