package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 输出选择展示规则（纯逻辑，便于单测）。
 *
 * 播放中显示“实际在用的输出”，其余状态显示“用户/定时任务设定的现场输出”，
 * 避免定时任务结束后，播放页与输出页仍停留在任务那套设备上。
 * 版本：0.01
 */
object OutputSelectionRules {

    /** 这些状态下输出已经建立或正在建立，界面应显示真实会话输出 */
    fun isActive(status: PlayerStateHolder.Status): Boolean = when (status) {
        PlayerStateHolder.Status.CONNECTING,
        PlayerStateHolder.Status.BUFFERING,
        PlayerStateHolder.Status.PLAYING -> true
        else -> false
    }

    fun displayOutputs(
        status: PlayerStateHolder.Status,
        sessionOutputs: List<OutputTarget>,
        selection: List<OutputTarget>
    ): List<OutputTarget> = when {
        isActive(status) && sessionOutputs.isNotEmpty() -> sessionOutputs
        selection.isNotEmpty() -> selection
        else -> sessionOutputs
    }
}
