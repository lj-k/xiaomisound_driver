package com.radio.xiaomiapp.data.entity

import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定时任务备用输出字段单元测试：默认空、解析与往返序列化
 * 版本：0.01
 */
class ScheduleTaskBackupTest {

    private fun task(backupSpec: String? = null) = ScheduleTask(
        name = "task",
        sourceId = 1,
        speakerId = 7,
        startTime = "08:00",
        stopTime = "09:00",
        backupOutputsSpec = backupSpec
    )

    @Test
    fun backupOutputTargets_emptyByDefault() {
        // 与 outputTargets() 不同：备用不回退 speakerId，空就是“不启用”
        assertTrue(task().backupOutputTargets().isEmpty())
        assertEquals(listOf(OutputTarget(7L)), task().outputTargets())
    }

    @Test
    fun backupOutputTargets_decodesSpec() {
        assertEquals(
            listOf(OutputTarget(9L), OutputTarget(null, ChannelMode.STEREO, LocalRoute.EARPIECE)),
            task("9:stereo;-2:stereo").backupOutputTargets()
        )
    }

    @Test
    fun backupSerializationRoundTrip() {
        val backup = listOf(
            OutputTarget(9L),
            OutputTarget(null, ChannelMode.STEREO, LocalRoute.EARPIECE)
        )
        assertEquals("9:stereo;-2:stereo", OutputTarget.encode(backup))
        assertEquals(backup, OutputTarget.decode(OutputTarget.encode(backup)))
        assertEquals(
            backup.distinctBy { it.key() },
            OutputTarget.decode(OutputTarget.encode(backup + backup))
        )
    }
}
