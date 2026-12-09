package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.player.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时任务触发广播接收器。
 * - ACTION_START_SCHEDULE：查出 source URL + speaker，启动 PlaybackService
 * - ACTION_STOP_SCHEDULE ：停止 PlaybackService 并重新为下一次调度
 */
class ScheduleReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val taskId = intent.getLongExtra(ScheduleScheduler.EXTRA_TASK_ID, -1)
        if (taskId <= 0) return

        val app = RadioApplication.getInstance(context)
        val pendingResult = goAsync()

        scope.launch {
            runCatching {
                val task = app.scheduleTaskRepository.getById(taskId) ?: return@runCatching
                when (action) {
                    ScheduleScheduler.ACTION_START_SCHEDULE -> handleStart(app, task)
                    ScheduleScheduler.ACTION_STOP_SCHEDULE -> handleStop(app, task)
                }
                // 链式重新调度下一次
                app.scheduleScheduler.reschedule(task.copy(isEnabled = task.isEnabled))
            }.onFailure {
                Log.e(TAG, "schedule action failed", it)
            }
            pendingResult.finish()
        }
    }

    private suspend fun handleStart(app: RadioApplication, task: ScheduleTask) {
        val source = app.radioSourceRepository.getById(task.sourceId) ?: return
        val speaker = task.speakerId?.let { app.speakerDeviceRepository.getById(it) }
        Log.i(TAG, "start schedule: ${task.name} -> ${source.name} speaker=$speaker")
        PlaybackService.start(app, source.streamUrl, speaker)
    }

    private fun handleStop(app: RadioApplication, task: ScheduleTask) {
        Log.i(TAG, "stop schedule: ${task.name}")
        PlaybackService.stop(app)
    }

    companion object {
        private const val TAG = "ScheduleReceiver"
    }
}
