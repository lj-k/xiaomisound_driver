package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.player.RadioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时触发广播接收器
 * version: 0.0.1
 */
class ScheduleReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ScheduleReceiver"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val taskId = intent.getLongExtra(ScheduleScheduler.EXTRA_TASK_ID, -1)
        val sourceId = intent.getLongExtra(ScheduleScheduler.EXTRA_SOURCE_ID, -1)
        val speakerId = intent.getLongExtra(ScheduleScheduler.EXTRA_SPEAKER_ID, -1)

        Log.i(TAG, "Received: $action for task $taskId, source $sourceId")

        val app = context.applicationContext as RadioApplication

        when (action) {
            ScheduleScheduler.ACTION_START_SCHEDULE -> {
                scope.launch {
                    // 获取音频源和音箱信息
                    val source = app.radioSourceRepository.getSourceById(sourceId)
                    if (source == null) {
                        Log.e(TAG, "Source not found: $sourceId")
                        return@launch
                    }

                    val url = source.streamUrl

                    val mode: String
                    val speaker: SpeakerDevice?
                    if (speakerId > 0) {
                        speaker = app.speakerDeviceRepository.getDeviceById(speakerId)
                        mode = RadioPlayer.MODE_SPEAKER
                    } else {
                        speaker = null
                        mode = RadioPlayer.MODE_LOCAL
                    }

                    // 启动播放服务
                    PlaybackService.startService(context, url, mode)

                    // 同时停止闹钟（停止时间会由独立闹钟触发）
                    // 如果需要，可以在这里设置一个临时的停止闹钟
                }
            }

            ScheduleScheduler.ACTION_STOP_SCHEDULE -> {
                val stopIntent = Intent(context, PlaybackService::class.java).apply {
                    setAction(PlaybackService.ACTION_STOP)
                }
                context.startService(stopIntent)
            }
        }
    }
}
