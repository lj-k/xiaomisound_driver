package com.radio.xiaomiapp.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放恢复策略单元测试：预缓冲重连退避与播放卡顿检测
 * 0.3.5：补充 BUFFERING 状态下位置前进不触发、位置冻结仍触发的用例。
 * 0.3.7：补充妙播矩阵连接重试策略 MiPlayRetryPolicy 的用例。
 * 版本：0.3.7
 */
class PlaybackRecoveryPolicyTest {

    // ============ ReconnectBackoff ============

    @Test
    fun reconnectBackoff_growsAndCapsAtTenSeconds() {
        assertEquals(1_000L, ReconnectBackoff.delayMs(1))
        assertEquals(2_000L, ReconnectBackoff.delayMs(2))
        assertEquals(4_000L, ReconnectBackoff.delayMs(3))
        assertEquals(8_000L, ReconnectBackoff.delayMs(4))
        assertEquals(10_000L, ReconnectBackoff.delayMs(5))
        assertEquals(10_000L, ReconnectBackoff.delayMs(9))
    }

    @Test
    fun reconnectBackoff_invalidAttemptReturnsPositiveDelay() {
        assertEquals(1_000L, ReconnectBackoff.delayMs(0))
        assertEquals(1_000L, ReconnectBackoff.delayMs(-3))
    }

    // ============ StallDetector：BUFFERING ============

    @Test
    fun stallDetector_bufferingTooLong_triggersAfterTimeout() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertFalse(detector.shouldRecover(40_000L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertTrue(detector.shouldRecover(46_000L, PlayerStateHolder.Status.BUFFERING, -1L))
    }

    @Test
    fun stallDetector_bufferingWithProgress_neverTriggers() {
        val detector = StallDetector()
        var now = 0L
        var position = 0L
        assertFalse(detector.shouldRecover(now, PlayerStateHolder.Status.BUFFERING, position))
        // 位置持续前进说明实际在播放，即使超过 45 秒也不应判定卡顿
        repeat(20) {
            now += 5_000L
            position += 5_000L
            assertFalse(detector.shouldRecover(now, PlayerStateHolder.Status.BUFFERING, position))
        }
        assertTrue(now > 45_000L)
    }

    @Test
    fun stallDetector_bufferingPositionFrozen_triggersAfterTimeout() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.BUFFERING, 1_000L))
        assertFalse(detector.shouldRecover(30_000L, PlayerStateHolder.Status.BUFFERING, 1_000L))
        assertTrue(detector.shouldRecover(46_000L, PlayerStateHolder.Status.BUFFERING, 1_000L))
    }

    // ============ StallDetector：PLAYING ============

    @Test
    fun stallDetector_playingWithProgress_neverTriggers() {
        val detector = StallDetector()
        var now = 0L
        var position = 0L
        assertFalse(detector.shouldRecover(now, PlayerStateHolder.Status.PLAYING, position))
        repeat(20) {
            now += 5_000L
            position += 5_000L
            assertFalse(detector.shouldRecover(now, PlayerStateHolder.Status.PLAYING, position))
        }
    }

    @Test
    fun stallDetector_playingFrozen_triggersAfterTimeout() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertFalse(detector.shouldRecover(30_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertTrue(detector.shouldRecover(61_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
    }

    @Test
    fun stallDetector_pausedClearsState() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertFalse(detector.shouldRecover(30_000L, PlayerStateHolder.Status.BUFFERING, -1L))
        // 暂停后不再上报，并清空累计计时
        assertFalse(detector.shouldRecover(31_000L, PlayerStateHolder.Status.PAUSED, -1L))
        assertFalse(detector.shouldRecover(32_000L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertFalse(detector.shouldRecover(70_000L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertTrue(detector.shouldRecover(80_000L, PlayerStateHolder.Status.BUFFERING, -1L))
    }

    @Test
    fun stallDetector_bufferingToPlaying_restartsFreezeTimer() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.BUFFERING, -1L))
        assertTrue(detector.shouldRecover(46_000L, PlayerStateHolder.Status.BUFFERING, -1L))
        // 切到播放后重新建立基准，不会立即判定卡顿
        assertFalse(detector.shouldRecover(50_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertFalse(detector.shouldRecover(100_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertTrue(detector.shouldRecover(115_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
    }

    @Test
    fun stallDetector_idleReturnsFalse() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.IDLE, -1L))
        assertFalse(detector.shouldRecover(90_000L, PlayerStateHolder.Status.ERROR, -1L))
        detector.reset()
        assertFalse(detector.shouldRecover(200_000L, PlayerStateHolder.Status.BUFFERING, -1L))
    }

    @Test
    fun stallDetector_unknownPositionDoesNotTrigger() {
        val detector = StallDetector()
        assertFalse(detector.shouldRecover(0L, PlayerStateHolder.Status.PLAYING, -1L))
        // 位置未知时不累积冻结计时
        assertFalse(detector.shouldRecover(70_000L, PlayerStateHolder.Status.PLAYING, -1L))
        assertFalse(detector.shouldRecover(80_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertFalse(detector.shouldRecover(120_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
        assertTrue(detector.shouldRecover(141_000L, PlayerStateHolder.Status.PLAYING, 1_000L))
    }

    // ============ StallRecoveryBudget ============

    @Test
    fun stallRecoveryBudget_allowsTwiceThenExhausted() {
        val budget = StallRecoveryBudget(cooldownMs = 60_000L, windowMs = 15 * 60_000L, maxRecoveries = 2)
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(0L))
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(70_000L))
        assertEquals(2, budget.used)
        assertEquals(StallRecoveryBudget.Decision.EXHAUSTED, budget.decide(140_000L))
    }

    @Test
    fun stallRecoveryBudget_cooldownBlocksImmediateRetry() {
        val budget = StallRecoveryBudget(cooldownMs = 60_000L, windowMs = 15 * 60_000L, maxRecoveries = 2)
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(0L))
        assertEquals(StallRecoveryBudget.Decision.COOLDOWN, budget.decide(30_000L))
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(61_000L))
    }

    @Test
    fun stallRecoveryBudget_windowResetsBudget() {
        val budget = StallRecoveryBudget(cooldownMs = 60_000L, windowMs = 15 * 60_000L, maxRecoveries = 2)
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(0L))
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(61_000L))
        assertEquals(StallRecoveryBudget.Decision.EXHAUSTED, budget.decide(122_000L))
        // 超过滚动窗口后重新获得配额
        assertEquals(StallRecoveryBudget.Decision.ALLOW, budget.decide(901_001L))
        assertEquals(1, budget.used)
    }

    // ============ MiPlayRetryPolicy ============

    @Test
    fun miPlayRetryPolicy_firstAttemptRunsImmediately() {
        assertEquals(0L, MiPlayRetryPolicy.delayBeforeAttemptMs(1))
    }

    @Test
    fun miPlayRetryPolicy_retryDelaysGrowToThreeSeconds() {
        assertEquals(2_000L, MiPlayRetryPolicy.delayBeforeAttemptMs(2))
        assertEquals(3_000L, MiPlayRetryPolicy.delayBeforeAttemptMs(3))
    }

    @Test
    fun miPlayRetryPolicy_outOfRangeAttemptUsesMaxDelay() {
        assertEquals(3_000L, MiPlayRetryPolicy.delayBeforeAttemptMs(0))
        assertEquals(3_000L, MiPlayRetryPolicy.delayBeforeAttemptMs(4))
    }

    @Test
    fun miPlayRetryPolicy_shouldRetryOnlyBeforeMaxAttempts() {
        assertTrue(MiPlayRetryPolicy.shouldRetry(1))
        assertTrue(MiPlayRetryPolicy.shouldRetry(2))
        assertFalse(MiPlayRetryPolicy.shouldRetry(3))
        assertFalse(MiPlayRetryPolicy.shouldRetry(4))
        assertEquals(3, MiPlayRetryPolicy.MAX_ATTEMPTS)
    }
}
