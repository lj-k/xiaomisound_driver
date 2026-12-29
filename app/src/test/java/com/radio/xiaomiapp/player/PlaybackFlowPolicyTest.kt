package com.radio.xiaomiapp.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放数据流策略单元测试：发送节流、上游速率监控、播放状态判定与延迟流可用性
 * 版本：0.4.6
 */
class PlaybackFlowPolicyTest {

    // ============ PacingThrottle ============

    @Test
    fun pacingThrottle_firstSendHasNoWait() {
        val throttle = PacingThrottle(16_000)
        assertEquals(0L, throttle.delayMs(0L))
        assertEquals(0L, throttle.delayMs(10_000L))
    }

    @Test
    fun pacingThrottle_waitIsCappedAtMaxSleep() {
        val throttle = PacingThrottle(16_000, maxSleepMs = 500L)
        // 一次性记入 1 秒的发送量，需要等待 1000ms，但被限制为 500ms
        throttle.onSent(16_000, 0L)
        assertEquals(500L, throttle.delayMs(0L))
        // 每秒 8000 字节对应 500ms，正好等于上限
        val halfRate = PacingThrottle(16_000, maxSleepMs = 500L)
        halfRate.onSent(8_000, 0L)
        assertEquals(500L, halfRate.delayMs(0L))
    }

    @Test
    fun pacingThrottle_waitReturnsToZeroAfterElapsed() {
        val throttle = PacingThrottle(16_000, maxSleepMs = 500L)
        throttle.onSent(8_000, 0L)
        assertEquals(500L, throttle.delayMs(0L))
        assertEquals(200L, throttle.delayMs(300L))
        assertEquals(0L, throttle.delayMs(500L))
        assertEquals(0L, throttle.delayMs(900L))
    }

    @Test
    fun pacingThrottle_accumulatesSuccessiveSends() {
        val throttle = PacingThrottle(16_000, maxSleepMs = 500L)
        throttle.onSent(16_000, 0L)
        assertEquals(500L, throttle.delayMs(0L))
        // 第二次发送在时间点 0 调用，基准取上一次的 1000ms，累计到 2000ms
        throttle.onSent(16_000, 0L)
        assertEquals(500L, throttle.delayMs(0L))
        assertEquals(500L, throttle.delayMs(1_500L))
        assertEquals(0L, throttle.delayMs(2_000L))
    }

    @Test
    fun pacingThrottle_resetClearsSchedule() {
        val throttle = PacingThrottle(16_000, maxSleepMs = 500L)
        throttle.onSent(16_000, 0L)
        assertEquals(500L, throttle.delayMs(0L))
        throttle.reset()
        assertEquals(0L, throttle.delayMs(0L))
    }

    // ============ UpstreamRateMonitor ============

    @Test
    fun upstreamRateMonitor_windowNotFullDoesNotReconnect() {
        val monitor = UpstreamRateMonitor()
        monitor.onBytes(1_024, 0L)
        assertFalse(monitor.shouldReconnect(30_000L, 16_000))
        assertFalse(monitor.shouldReconnect(59_999L, 16_000))
    }

    @Test
    fun upstreamRateMonitor_noDataReportsZero() {
        val monitor = UpstreamRateMonitor()
        assertEquals(0L, monitor.measuredBytesPerSecond(60_000L))
        assertFalse(monitor.shouldReconnect(60_000L, 16_000))
    }

    @Test
    fun upstreamRateMonitor_slowUpstreamRequestsReconnect() {
        val monitor = UpstreamRateMonitor()
        // 60 秒内仅 10KB，约 166B/s，远低于名义码率
        monitor.onBytes(10_240, 0L)
        assertEquals(170L, monitor.measuredBytesPerSecond(60_000L))
        assertTrue(monitor.shouldReconnect(60_000L, 16_000))
    }

    @Test
    fun upstreamRateMonitor_normalUpstreamKeepsConnection() {
        val monitor = UpstreamRateMonitor()
        // 60 秒内 240KB，约 4000B/s，高于阈值（绝对 1KB/s 与名义 1/10 的较大者）
        monitor.onBytes(245_760, 0L)
        assertEquals(4_096L, monitor.measuredBytesPerSecond(60_000L))
        assertFalse(monitor.shouldReconnect(60_000L, 16_000))
    }

    @Test
    fun upstreamRateMonitor_resetsWindowAfterTrigger() {
        val monitor = UpstreamRateMonitor()
        monitor.onBytes(10_240, 0L)
        assertTrue(monitor.shouldReconnect(60_000L, 16_000))
        // 触发后窗口清空，需重新累积满窗口才会再次判定
        assertEquals(0L, monitor.measuredBytesPerSecond(61_000L))
        assertFalse(monitor.shouldReconnect(62_000L, 16_000))
        monitor.onBytes(1_024, 70_000L)
        assertFalse(monitor.shouldReconnect(120_000L, 16_000))
        assertTrue(monitor.shouldReconnect(130_000L, 16_000))
    }

    // ============ PlaybackStatusResolver ============

    @Test
    fun playbackStatusResolver_withoutAppDecodeIsPlaying() {
        assertEquals(
            PlayerStateHolder.Status.PLAYING,
            PlaybackStatusResolver.resolve(appDecodeStarted = false, playerReady = false)
        )
    }

    @Test
    fun playbackStatusResolver_decodingNotReadyIsBuffering() {
        assertEquals(
            PlayerStateHolder.Status.BUFFERING,
            PlaybackStatusResolver.resolve(appDecodeStarted = true, playerReady = false)
        )
    }

    @Test
    fun playbackStatusResolver_playerReadyIsPlaying() {
        assertEquals(
            PlayerStateHolder.Status.PLAYING,
            PlaybackStatusResolver.resolve(appDecodeStarted = true, playerReady = true)
        )
    }

    // ============ TimeshiftAdequacy ============

    @Test
    fun timeshiftAdequacy_insufficientBufferFallsBackToLive() {
        // 2026-12-29 日志：8 分钟只录到 151,249 字节 ≈ 25 秒，必须回退实时流
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds = 25, minSeconds = 60))
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds = 59, minSeconds = 60))
    }

    @Test
    fun timeshiftAdequacy_enoughBufferUsesDelayedStream() {
        assertTrue(TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds = 60, minSeconds = 60))
        assertTrue(TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds = 600, minSeconds = 60))
    }

    @Test
    fun timeshiftAdequacy_requiredSecondsIsHalfOfTarget() {
        // 10 分钟预缓冲：要求 300 秒；2 分钟预缓冲：仍只要求下限 60 秒
        assertEquals(300L, TimeshiftAdequacy.requiredSeconds(targetSeconds = 600))
        assertEquals(60L, TimeshiftAdequacy.requiredSeconds(targetSeconds = 120))
        assertEquals(60L, TimeshiftAdequacy.requiredSeconds(targetSeconds = 0))
        // 冻结后恢复到 171 秒仍不够 10 分钟任务的一半
        val required = TimeshiftAdequacy.requiredSeconds(targetSeconds = 600)
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(bufferedSeconds = 171, minSeconds = required))
    }

    // ============ BitrateSmoother ============

    @Test
    fun bitrateSmoother_limitsBurstUpswing() {
        val smoother = BitrateSmoother(initialBytesPerSecond = 6000)
        // 服务器突发实测 9168 B/s，只允许上调 20% → 7200
        assertEquals(7200, smoother.next(9168))
        assertEquals(7200, smoother.bytesPerSecond)
    }

    @Test
    fun bitrateSmoother_ignoresTooLowReadings() {
        val smoother = BitrateSmoother(initialBytesPerSecond = 6000)
        assertEquals(6000, smoother.next(3000))  // 低于 4000 B/s 下限，忽略
        assertEquals(6000, smoother.next(4000))  // 恰好等于下限也忽略
        assertEquals(5000, smoother.next(5000))  // 正常读数按实测逼近，受 4800~7200 限幅
    }
}
