package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.player.PlayerStateHolder

/**
 * 定时任务输出判定：决定到点触发时能否直接复用当前播放。
 * 复用必须同时满足同电台、正在播放、输出与任务配置完全一致，
 * 否则按任务输出重新拉起，避免沿用“输出”页/上次会话的选择。
 * 版本：0.01
 */
object ScheduleOutputResolver {

    /** PlayerStateHolder.State 的输出还原为 OutputTarget（deviceId<=0 视为本机） */
    fun stateTargets(state: PlayerStateHolder.State): List<OutputTarget> =
        state.outputs
            .map { OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute) }
            .ifEmpty { OutputTarget.single(state.deviceId.takeIf { it > 0 }) }

    /**
     * 是否可以直接复用当前播放：
     * - 电台必须是 stationId；
     * - 状态必须是 PLAYING/BUFFERING/CONNECTING（PAUSED/IDLE/ERROR 一律 false）；
     * - 当前输出与任务输出编码后必须完全一致（用 OutputTarget.encode 比较）。
     */
    fun canReuseCurrentPlayback(
        state: PlayerStateHolder.State,
        stationId: Long,
        taskTargets: List<OutputTarget>
    ): Boolean {
        if (state.stationId != stationId) return false
        val reusable = when (state.status) {
            PlayerStateHolder.Status.PLAYING,
            PlayerStateHolder.Status.BUFFERING,
            PlayerStateHolder.Status.CONNECTING -> true
            else -> false
        }
        if (!reusable) return false
        return OutputTarget.encode(stateTargets(state)) == OutputTarget.encode(taskTargets)
    }
}
