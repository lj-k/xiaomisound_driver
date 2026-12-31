package com.radio.xiaomiapp.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.core.util.DeviceDiagnostics
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.player.OutputSelectionStore
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.player.PlayerStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 定时任务触发接收器
 * 0.3.4：到点触发改为按任务输出重新拉起（PAUSED 不再直接 resume），修复定时任务输出被“输出”页选择覆盖。
 * 0.3.7：触发播放日志补充任务音量与预缓冲分钟数，便于排查定时播放延迟。
 * 0.4.0：触发播放时传递音量渐进秒数（仅新建播放会话，复用分支直接 setVolume）。
 * 0.4.11：触发播放时把任务备用输出传给播放服务（主输出全部连不上时改用备用）。
 * 版本：0.4.11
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

    /** 开始前 N 分钟（任务配置的预缓冲分钟数）：录制音频流到本地，到点播放延迟流 */
    private suspend fun handlePrepare(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId) ?: return
        if (!task.isEnabled) return
        val station = app.stationRepository.getById(task.sourceId) ?: return
        val current = PlayerStateHolder.state.value
        val playingSame = current.stationId == station.id &&
            (current.status == PlayerStateHolder.Status.PLAYING ||
                current.status == PlayerStateHolder.Status.BUFFERING)
        if (playingSame) {
            app.scheduleRepository.setLastResult(taskId, "已在播放，等待定时开始：${station.name}")
            AppLog.i("ScheduleReceiver", "任务 $taskId 音源已在播放，无需预缓冲")
            return
        }
        val playingOther = current.status == PlayerStateHolder.Status.PLAYING ||
            current.status == PlayerStateHolder.Status.BUFFERING ||
            current.status == PlayerStateHolder.Status.CONNECTING
        if (playingOther) {
            app.scheduleRepository.setLastResult(taskId, "跳过预缓冲：正在播放其他内容")
            AppLog.i("ScheduleReceiver", "任务 $taskId 跳过预缓冲，避免打断当前播放")
            return
        }

        acquireWakeLock(context)
        val minutes = task.preloadMinutes.coerceIn(0, 60)
        if (minutes <= 0) {
            app.scheduleRepository.setLastResult(taskId, "未启用预缓冲：${station.name}")
            return
        }
        AppLog.i(
            "ScheduleReceiver",
            "[调度] 预缓冲触发 任务 $taskId 计划开始=${task.startTime} " +
                "实际=${TimeUtils.formatDateTime(System.currentTimeMillis())} " +
                "预缓冲=${minutes}分钟 电台=${station.name} " +
                "环境=${DeviceDiagnostics.snapshot(context)}"
        )
        app.scheduleScheduler.markPreload(taskId, station.id, current.volume)
        val started = PlaybackService.prepareTimeshift(
            context,
            station.id,
            task.speakerId,
            minutes
        )
        if (!started) {
            app.scheduleScheduler.clearPreload(taskId)
            app.scheduleRepository.setLastResult(taskId, "预缓冲失败：无法启动播放服务")
            AppLog.w("ScheduleReceiver", "任务 $taskId 预缓冲启动失败")
            return
        }
        app.scheduleRepository.setLastResult(taskId, "预缓冲中：${station.name}（${minutes}分钟）")
        AppLog.i("ScheduleReceiver", "任务 $taskId 开始预缓冲 ${station.name}，${minutes} 分钟")
    }

    private suspend fun handleStart(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId) ?: run {
            AppLog.w("ScheduleReceiver", "任务 $taskId 不存在")
            PlaybackService.stop(context)
            return
        }
        if (!task.isEnabled) {
            AppLog.i("ScheduleReceiver", "任务 $taskId 已禁用，清理预缓冲")
            app.scheduleScheduler.stopPreloadIfTask(taskId)
            PlaybackService.stop(context)
            return
        }
        val station = app.stationRepository.getById(task.sourceId)
        if (station == null) {
            app.scheduleRepository.setLastResult(taskId, "失败：电台已删除")
            app.scheduleScheduler.stopPreloadIfTask(taskId)
            PlaybackService.stop(context)
            AppLog.w("ScheduleReceiver", "任务 $taskId 的电台不存在")
            return
        }

        acquireWakeLock(context)
        val shouldPlay = app.scheduleScheduler.onStartFired(task)
        if (!shouldPlay) {
            app.scheduleScheduler.stopPreloadIfTask(taskId)
            PlaybackService.stop(context)
            return
        }
        // 只有“正在播放且输出与任务完全一致”才复用；PAUSED 一律重新拉起，
        // 避免 resume 走引擎重建分支时沿用“输出”页/上次会话的输出。
        val taskTargets = task.outputTargets()
        val state = PlayerStateHolder.state.value
        val reuse = ScheduleOutputResolver.canReuseCurrentPlayback(state, station.id, taskTargets)
        if (reuse) {
            // 复用时输出本就与任务一致，仍显式把来源标记为定时任务，界面上能看出是任务接管
            OutputSelectionStore.set(context, taskTargets, OutputSelectionStore.Origin.SCHEDULE)
            PlaybackService.setVolume(context, task.volume)
            app.scheduleScheduler.clearPreload(taskId)
            app.scheduleRepository.setLastResult(taskId, "已触发（复用当前播放）：${station.name}")
            AppLog.i("ScheduleReceiver", "任务 $taskId 复用当前播放并恢复音量 ${station.name} 输出=${OutputTarget.encode(taskTargets)}")
        } else {
            val taskSpec = OutputTarget.encode(taskTargets)
            val taskBackup = task.backupOutputTargets()
            val taskFade = task.fadeInSeconds.coerceIn(0, 300)
            AppLog.i(
                "ScheduleReceiver",
                "[调度] 到点触发 任务 $taskId 计划开始=${task.startTime} " +
                    "实际=${TimeUtils.formatDateTime(System.currentTimeMillis())} " +
                    "电台=${station.name} 任务输出=$taskSpec " +
                    "备用输出=${OutputTarget.encode(taskBackup)}" +
                    " 音量=${task.volume} 预缓冲=${task.preloadMinutes}分钟 渐进=${taskFade}秒" +
                    " 重复=${task.repeatMode} 当前状态=${state.status}" +
                    " 环境=${DeviceDiagnostics.snapshot(context)}"
            )
            val started = PlaybackService.play(
                context,
                station.id,
                taskTargets,
                task.volume,
                useTimeshift = true,
                fadeInSeconds = taskFade,
                origin = OutputSelectionStore.Origin.SCHEDULE,
                backupOutputs = taskBackup
            )
            app.scheduleScheduler.clearPreload(taskId)
            if (started) {
                // 是否真的切到备用由播放服务在后台决定，这里只标注“已配置备用”，便于事后追查
                app.scheduleRepository.setLastResult(
                    taskId,
                    if (taskBackup.isEmpty()) {
                        "已触发：${station.name}"
                    } else {
                        "已触发：${station.name}（已配置备用输出，主输出连不上时自动改用）"
                    }
                )
                AppLog.i("ScheduleReceiver", "任务 $taskId 播放服务已拉起 ${station.name} 输出=$taskSpec")
            } else {
                app.scheduleRepository.setLastResult(taskId, "失败：无法启动播放服务")
                AppLog.w("ScheduleReceiver", "任务 $taskId 启动播放服务被系统拒绝")
            }
        }
    }

    private suspend fun handleStop(context: Context, app: RadioApplication, taskId: Long) {
        val task = app.scheduleRepository.getById(taskId)
        app.scheduleScheduler.onStopFired(taskId)
        app.scheduleScheduler.clearPreload(taskId)
        val state = PlayerStateHolder.state.value
        val sameSource = task != null && state.stationId == task.sourceId
        if (sameSource || state.status == PlayerStateHolder.Status.IDLE) {
            PlaybackService.stop(context)
        } else {
            AppLog.i("ScheduleReceiver", "用户已切换其他内容，跳过停止播放")
        }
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
