package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.player.PlayerStateHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定时任务输出判定单元测试：复用当前播放的前提与输出还原
 * 版本：0.01
 */
class ScheduleOutputResolverTest {

    private val stationA = 11L
    private val stationB = 22L

    private fun state(
        stationId: Long = stationA,
        status: PlayerStateHolder.Status = PlayerStateHolder.Status.PLAYING,
        outputs: List<PlayerStateHolder.OutputState> = emptyList(),
        deviceId: Long = -1L
    ) = PlayerStateHolder.State(
        stationId = stationId,
        status = status,
        outputs = outputs,
        deviceId = deviceId
    )

    private fun device(
        id: Long,
        channels: ChannelMode = ChannelMode.STEREO
    ) = PlayerStateHolder.OutputState(
        deviceId = id,
        deviceName = "设备$id",
        mode = PlayerStateHolder.Mode.MULTI,
        channels = channels
    )

    private fun local(
        channels: ChannelMode = ChannelMode.STEREO,
        route: LocalRoute = LocalRoute.SPEAKER
    ) = PlayerStateHolder.OutputState(
        deviceId = -1L,
        deviceName = "手机本机",
        mode = PlayerStateHolder.Mode.LOCAL,
        channels = channels,
        localRoute = route
    )

    @Test
    fun playing_sameStationSameOutputs_reuses() {
        val current = state(outputs = listOf(device(9L), local()))
        val taskTargets = listOf(OutputTarget(9L), OutputTarget(null))
        assertTrue(ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, taskTargets))
    }

    @Test
    fun paused_sameStationSameOutputs_doesNotReuse() {
        // 关键回归：0.3.1 起 App 启动会恢复上次会话为 PAUSED，
        // 此时直接 resume 会按“输出”页选择重建引擎，必须改为按任务输出重新拉起。
        val current = state(status = PlayerStateHolder.Status.PAUSED, outputs = listOf(device(9L), local()))
        val taskTargets = listOf(OutputTarget(9L), OutputTarget(null))
        assertFalse(ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, taskTargets))
    }

    @Test
    fun playing_sameStationDifferentOutputs_doesNotReuse() {
        val current = state(outputs = listOf(device(9L), local()))
        val taskTargets = listOf(OutputTarget(7L), OutputTarget(null))
        assertFalse(ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, taskTargets))
        // 声道不同同样视为不同输出
        val sameDeviceOtherChannel = listOf(OutputTarget(9L, ChannelMode.LEFT), OutputTarget(null))
        assertFalse(
            ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, sameDeviceOtherChannel)
        )
    }

    @Test
    fun playing_differentStation_doesNotReuse() {
        val current = state(stationId = stationB, outputs = listOf(device(9L), local()))
        val taskTargets = listOf(OutputTarget(9L), OutputTarget(null))
        assertFalse(ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, taskTargets))
    }

    @Test
    fun bufferingOrConnecting_sameOutputs_reuses() {
        val taskTargets = listOf(OutputTarget(9L))
        val buffering = state(status = PlayerStateHolder.Status.BUFFERING, outputs = listOf(device(9L)))
        val connecting = state(status = PlayerStateHolder.Status.CONNECTING, outputs = listOf(device(9L)))
        assertTrue(ScheduleOutputResolver.canReuseCurrentPlayback(buffering, stationA, taskTargets))
        assertTrue(ScheduleOutputResolver.canReuseCurrentPlayback(connecting, stationA, taskTargets))
        // IDLE/ERROR 不可复用
        assertFalse(
            ScheduleOutputResolver.canReuseCurrentPlayback(
                state(status = PlayerStateHolder.Status.IDLE, outputs = listOf(device(9L))),
                stationA,
                taskTargets
            )
        )
        assertFalse(
            ScheduleOutputResolver.canReuseCurrentPlayback(
                state(status = PlayerStateHolder.Status.ERROR, outputs = listOf(device(9L))),
                stationA,
                taskTargets
            )
        )
    }

    @Test
    fun emptyStateOutputs_fallsBackToSingleDevice() {
        val current = state(outputs = emptyList(), deviceId = 9L)
        assertEquals(listOf(OutputTarget(9L)), ScheduleOutputResolver.stateTargets(current))
        assertTrue(
            ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, OutputTarget.single(9L))
        )
        // deviceId<=0 时回退为本机扬声器
        val localOnly = state(outputs = emptyList(), deviceId = -1L)
        assertEquals(listOf(OutputTarget(null)), ScheduleOutputResolver.stateTargets(localOnly))
    }

    @Test
    fun stateTargets_keepsChannelsAndLocalRoute() {
        val current = state(outputs = listOf(device(9L, ChannelMode.RIGHT), local(ChannelMode.LEFT, LocalRoute.EARPIECE)))
        val expected = listOf(
            OutputTarget(9L, ChannelMode.RIGHT),
            OutputTarget(null, ChannelMode.LEFT, LocalRoute.EARPIECE)
        )
        assertEquals(expected, ScheduleOutputResolver.stateTargets(current))
        assertEquals(OutputTarget.encode(expected), OutputTarget.encode(ScheduleOutputResolver.stateTargets(current)))
        assertTrue(ScheduleOutputResolver.canReuseCurrentPlayback(current, stationA, expected))
    }
}
