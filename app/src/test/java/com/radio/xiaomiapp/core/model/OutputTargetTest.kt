package com.radio.xiaomiapp.core.model

import com.radio.xiaomiapp.data.entity.ScheduleTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多输出设备序列化与声道解析。
 * 版本：0.02
 */
class OutputTargetTest {

    @Test
    fun encodeAndDecode_roundTrip() {
        val targets = listOf(
            OutputTarget(null, ChannelMode.STEREO),
            OutputTarget(12L, ChannelMode.LEFT),
            OutputTarget(34L, ChannelMode.RIGHT),
            OutputTarget(56L, ChannelMode.MIX)
        )
        val spec = OutputTarget.encode(targets)
        assertEquals(targets, OutputTarget.decode(spec))
    }

    @Test
    fun decode_fallsBackToStereoAndIgnoresInvalid() {
        val decoded = OutputTarget.decode("-1:left;7;bad;8:unknown;9:right")
        assertEquals(4, decoded.size)
        assertEquals(ChannelMode.LEFT, decoded[0].channels)
        assertEquals(null, decoded[0].deviceId)
        assertEquals(ChannelMode.STEREO, decoded[1].channels)
        assertEquals(7L, decoded[1].deviceId)
        assertEquals(ChannelMode.STEREO, decoded[2].channels)
        assertEquals(ChannelMode.RIGHT, decoded[3].channels)
    }

    @Test
    fun encode_dedupesAndLimits() {
        val duplicates = (1..12L).map { OutputTarget(it, ChannelMode.STEREO) } +
            OutputTarget(1L, ChannelMode.LEFT)
        val decoded = OutputTarget.decode(OutputTarget.encode(duplicates))
        assertEquals(OutputTarget.MAX_OUTPUTS, decoded.size)
        assertEquals(ChannelMode.STEREO, decoded.first().channels)
    }

    @Test
    fun decode_emptyMeansUnset() {
        assertTrue(OutputTarget.decode(null).isEmpty())
        assertTrue(OutputTarget.decode("").isEmpty())
        assertTrue(OutputTarget.decode(" ; ").isEmpty())
    }

    @Test
    fun localRoutes_useDistinctIds() {
        val targets = listOf(
            OutputTarget(null, ChannelMode.STEREO, LocalRoute.SPEAKER),
            OutputTarget(null, ChannelMode.LEFT, LocalRoute.EARPIECE),
            OutputTarget(null, ChannelMode.RIGHT, LocalRoute.BLUETOOTH)
        )
        val spec = OutputTarget.encode(targets)
        assertTrue(spec.contains("-1:"))
        assertTrue(spec.contains("-2:"))
        assertTrue(spec.contains("-3:"))
        val decoded = OutputTarget.decode(spec)
        assertEquals(3, decoded.size)
        assertEquals(LocalRoute.EARPIECE, decoded[1].localRoute)
        assertEquals(LocalRoute.BLUETOOTH, decoded[2].localRoute)
    }

    @Test
    fun channelMode_fromIsCaseInsensitive() {
        assertEquals(ChannelMode.LEFT, ChannelMode.from("LEFT"))
        assertEquals(ChannelMode.RIGHT, ChannelMode.from(" right "))
        assertEquals(ChannelMode.STEREO, ChannelMode.from("nope"))
    }

    @Test
    fun decode_ignoresMalformedBackupSpec() {
        // 备用输出列表里混入坏数据时不炸，只保留合法项
        assertEquals(listOf(OutputTarget(9L)), OutputTarget.decode("abc;9:stereo;,;"))
    }

    @Test
    fun scheduleTask_fallsBackToSpeakerId() {
        val task = ScheduleTask(
            name = "task",
            sourceId = 1,
            speakerId = 9,
            startTime = "08:00",
            stopTime = "09:00"
        )
        assertEquals(listOf(OutputTarget(9L)), task.outputTargets())

        val multi = task.copy(outputsSpec = "-1:left;9:right")
        assertEquals(
            listOf(OutputTarget(null, ChannelMode.LEFT), OutputTarget(9L, ChannelMode.RIGHT)),
            multi.outputTargets()
        )
    }
}
