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
 * 播放中显示真实会话输出，其余状态显示现场选择，避免定时任务输出残留。
 * 版本：0.01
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
    fun `播放中优先显示会话真实输出`() {
        val shown = OutputSelectionRules.displayOutputs(
            PlayerStateHolder.Status.PLAYING,
            scheduled,
            bluetooth
        )
        assertEquals(OutputTarget.encode(scheduled), OutputTarget.encode(shown))
    }

    @Test
    fun `空闲时显示现场选择而不是上次会话`() {
        val shown = OutputSelectionRules.displayOutputs(
            PlayerStateHolder.Status.IDLE,
            scheduled,
            bluetooth
        )
        assertEquals(OutputTarget.encode(bluetooth), OutputTarget.encode(shown))
    }

    @Test
    fun `出错时显示现场选择便于按新设备重试`() {
        val shown = OutputSelectionRules.displayOutputs(
            PlayerStateHolder.Status.ERROR,
            scheduled,
            bluetooth
        )
        assertEquals(OutputTarget.encode(bluetooth), OutputTarget.encode(shown))
    }

    @Test
    fun `现场选择为空时回退会话输出`() {
        val shown = OutputSelectionRules.displayOutputs(
            PlayerStateHolder.Status.IDLE,
            scheduled,
            emptyList()
        )
        assertEquals(OutputTarget.encode(scheduled), OutputTarget.encode(shown))
    }

    @Test
    fun `播放中但会话输出为空时回退现场选择`() {
        val shown = OutputSelectionRules.displayOutputs(
            PlayerStateHolder.Status.CONNECTING,
            emptyList(),
            bluetooth
        )
        assertEquals(OutputTarget.encode(bluetooth), OutputTarget.encode(shown))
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
