package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定时任务备用输出策略单元测试：切换判定与备用集合筛选
 * 版本：0.01
 */
class ScheduleBackupPolicyTest {

    @Test
    fun shouldSwitch_trueOnlyWhenNothingStarted() {
        // 一台都没连上才切换
        assertTrue(ScheduleBackupPolicy.shouldSwitch(0, false))
        // 部分成功保持现状，不打断已经在出声的输出
        assertFalse(ScheduleBackupPolicy.shouldSwitch(1, false))
        assertFalse(ScheduleBackupPolicy.shouldSwitch(2, false))
    }

    @Test
    fun shouldSwitch_falseAfterAttempted() {
        // 本次会话已切换过一次，不再切换（防主→备→主死循环）
        assertFalse(ScheduleBackupPolicy.shouldSwitch(0, true))
    }

    @Test
    fun selectBackup_returnsConfiguredBackup() {
        val backup = listOf(OutputTarget(9L))
        val attempted = listOf(OutputTarget(7L))
        assertEquals(
            listOf(OutputTarget(9L)),
            ScheduleBackupPolicy.selectBackup(backup, attempted, setOf(7L, 9L))
        )
    }

    @Test
    fun selectBackup_dropsTargetsAlreadyTried() {
        val backup = listOf(OutputTarget(9L))
        val attempted = listOf(OutputTarget(9L))
        assertTrue(ScheduleBackupPolicy.selectBackup(backup, attempted, setOf(9L)).isEmpty())
    }

    @Test
    fun selectBackup_dropsSameDeviceDifferentChannel() {
        // key() 只按设备比较（本机按路由），声道不同也算同一台
        val backup = listOf(OutputTarget(9L, ChannelMode.LEFT))
        val attempted = listOf(OutputTarget(9L, ChannelMode.STEREO))
        assertTrue(ScheduleBackupPolicy.selectBackup(backup, attempted, setOf(9L)).isEmpty())
    }

    @Test
    fun selectBackup_keepsDifferentChannelWhenDeviceNotTried() {
        val backup = listOf(OutputTarget(8L, ChannelMode.LEFT))
        val attempted = listOf(OutputTarget(9L))
        assertEquals(
            listOf(OutputTarget(8L, ChannelMode.LEFT)),
            ScheduleBackupPolicy.selectBackup(backup, attempted, setOf(8L, 9L))
        )
    }

    @Test
    fun selectBackup_dropsDeletedDevices() {
        val backup = listOf(OutputTarget(5L), OutputTarget(6L))
        assertEquals(
            listOf(OutputTarget(6L)),
            ScheduleBackupPolicy.selectBackup(backup, emptyList(), setOf(6L))
        )
    }

    @Test
    fun selectBackup_localTargetAlwaysKept() {
        val backup = listOf(OutputTarget(null, ChannelMode.STEREO, LocalRoute.EARPIECE))
        assertEquals(
            backup,
            ScheduleBackupPolicy.selectBackup(backup, listOf(OutputTarget(9L)), emptySet())
        )
    }

    @Test
    fun selectBackup_localRouteDistinguished() {
        val backup = listOf(
            OutputTarget(null, ChannelMode.STEREO, LocalRoute.SPEAKER),
            OutputTarget(null, ChannelMode.STEREO, LocalRoute.BLUETOOTH)
        )
        assertEquals(2, ScheduleBackupPolicy.selectBackup(backup, emptyList(), emptySet()).size)
        // 主输出已试过扬声器时，只保留蓝牙
        val remaining = ScheduleBackupPolicy.selectBackup(
            backup,
            listOf(OutputTarget(null, ChannelMode.STEREO, LocalRoute.SPEAKER)),
            emptySet()
        )
        assertEquals(listOf(OutputTarget(null, ChannelMode.STEREO, LocalRoute.BLUETOOTH)), remaining)
    }

    @Test
    fun selectBackup_emptyWhenNoBackup() {
        assertTrue(ScheduleBackupPolicy.selectBackup(emptyList(), listOf(OutputTarget(9L)), setOf(9L)).isEmpty())
    }

    @Test
    fun selectBackup_dedupesAndCapsAtMax() {
        val backup = (1..9L).map { OutputTarget(it) } + OutputTarget(1L, ChannelMode.LEFT)
        val selected = ScheduleBackupPolicy.selectBackup(
            backup,
            emptyList(),
            (1..9L).toSet()
        )
        assertEquals(OutputTarget.MAX_OUTPUTS, selected.size)
        assertEquals(selected.size, selected.distinctBy { it.key() }.size)
    }

    @Test
    fun hasUsableBackup_trueWhenEmpty() {
        assertTrue(ScheduleBackupPolicy.hasUsableBackup(emptyList(), listOf(OutputTarget(9L))))
    }

    @Test
    fun hasUsableBackup_falseWhenFullyOverlapped() {
        assertFalse(
            ScheduleBackupPolicy.hasUsableBackup(
                listOf(OutputTarget(9L)),
                listOf(OutputTarget(9L))
            )
        )
    }

    @Test
    fun hasUsableBackup_trueWhenPartiallyOverlapped() {
        assertTrue(
            ScheduleBackupPolicy.hasUsableBackup(
                listOf(OutputTarget(9L), OutputTarget(8L)),
                listOf(OutputTarget(9L))
            )
        )
    }
}
