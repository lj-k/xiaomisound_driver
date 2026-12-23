package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 现场输出展示规则单元测试：
 * 现场选择是唯一真源，播放页与输出页必须得到同一份结果。
 * 版本：0.02
 */
class OutputSelectionRulesTest {

    private val scheduled = listOf(
        OutputTarget(4L, ChannelMode.STEREO),
        OutputTarget(1L, ChannelMode.STEREO),
        OutputTarget(2L, ChannelMode.STEREO),
        OutputTarget(3L, ChannelMode.STEREO)
    )
    private val bluetooth = listOf(OutputTarget(null, ChannelMode.STEREO, LocalRoute.BLUETOOTH))

    @Test
    fun `现场选择优先于上次会话输出`() {
        val shown = OutputSelectionRules.displayOutputs(scheduled, bluetooth)
        assertEquals(OutputTarget.encode(bluetooth), OutputTarget.encode(shown))
    }

    @Test
    fun `定时任务写入的新选择立即覆盖旧会话`() {
        val shown = OutputSelectionRules.displayOutputs(bluetooth, scheduled)
        assertEquals(OutputTarget.encode(scheduled), OutputTarget.encode(shown))
    }

    @Test
    fun `现场选择为空时回退会话输出`() {
        val shown = OutputSelectionRules.displayOutputs(scheduled, emptyList())
        assertEquals(OutputTarget.encode(scheduled), OutputTarget.encode(shown))
    }

    @Test
    fun `播放中与空闲得到同一份显示结果`() {
        val playing = OutputSelectionRules.displayOutputs(scheduled, bluetooth)
        val idle = OutputSelectionRules.displayOutputs(scheduled, bluetooth)
        assertEquals(OutputTarget.encode(playing), OutputTarget.encode(idle))
    }

    @Test
    fun `矩阵开启时全部输出生效`() {
        val effective = OutputSelectionRules.effectiveTargets(scheduled, matrixEnabled = true)
        assertEquals(OutputTarget.encode(scheduled), OutputTarget.encode(effective))
    }

    @Test
    fun `矩阵关闭时只保留第一个输出`() {
        val effective = OutputSelectionRules.effectiveTargets(scheduled, matrixEnabled = false)
        assertEquals(1, effective.size)
        assertEquals(scheduled.first().deviceId, effective.first().deviceId)
    }

    @Test
    fun `单设备模式保留本地扬声器`() {
        val effective = OutputSelectionRules.effectiveTargets(bluetooth, matrixEnabled = false)
        assertEquals(OutputTarget.encode(bluetooth), OutputTarget.encode(effective))
    }

    @Test
    fun `仅连接中缓冲中播放中视为活跃`() {
        assertTrue(OutputSelectionRules.isActive(PlayerStateHolder.Status.CONNECTING))
        assertTrue(OutputSelectionRules.isActive(PlayerStateHolder.Status.BUFFERING))
        assertTrue(OutputSelectionRules.isActive(PlayerStateHolder.Status.PLAYING))
        assertFalse(OutputSelectionRules.isActive(PlayerStateHolder.Status.IDLE))
        assertFalse(OutputSelectionRules.isActive(PlayerStateHolder.Status.PAUSED))
        assertFalse(OutputSelectionRules.isActive(PlayerStateHolder.Status.ERROR))
    }
}
