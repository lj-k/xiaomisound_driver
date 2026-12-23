package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 输出展示规则（纯逻辑，便于单测）。
 *
 * 现场选择是唯一真源：只要它非空，播放页与输出页都显示同一份选择；
 * 仅当现场选择为空时才回退到当前会话输出。这样两个页面不会出现
 * “播放页显示任务设备、输出页显示蓝牙”的错位。
 * 版本：0.02
 */
object OutputSelectionRules {

    /** 这些状态下输出已经建立或正在建立，改输出需要重启播放 */
    fun isActive(status: PlayerStateHolder.Status): Boolean = when (status) {
        PlayerStateHolder.Status.CONNECTING,
        PlayerStateHolder.Status.BUFFERING,
        PlayerStateHolder.Status.PLAYING -> true
        else -> false
    }

    fun displayOutputs(
        sessionOutputs: List<OutputTarget>,
        selection: List<OutputTarget>
    ): List<OutputTarget> = selection.ifEmpty { sessionOutputs }

    /**
     * 实际参与播放的输出：
     * 矩阵开启时全部生效；矩阵关闭时只取第一个，形成单设备直出。
     */
    fun effectiveTargets(
        requested: List<OutputTarget>,
        matrixEnabled: Boolean
    ): List<OutputTarget> = if (matrixEnabled) requested else requested.take(1)
}
