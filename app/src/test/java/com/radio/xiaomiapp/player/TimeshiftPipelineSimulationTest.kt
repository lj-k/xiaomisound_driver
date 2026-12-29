package com.radio.xiaomiapp.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * 预缓冲链路模拟测试：不依赖真机与真实电台，用生产类
 * （TimeshiftWindow / PacingThrottle / UpstreamRateMonitor / TimeshiftAdequacy）
 * 在虚拟时钟上重放“录制 → 缓冲 → 到点开播 → 延迟流发送”的整条链路。
 *
 * 基线来自 2026-12-29 07:30~07:41 的真实日志：
 * - 名义码率 6000 B/s（实测该台为恒定 48kbps MP3，帧解析 3100 帧/81 秒）
 * - 容量 4,320,000 字节、窗口 720 秒
 * - 07:38:01 写入位置 151,249；07:38:07 写入位置 306,730（进程被冻结后解冻）
 * 版本：0.02
 */
class TimeshiftPipelineSimulationTest {

    private companion object {
        /** 48kbps，与日志“码率=6000B/s”一致 */
        const val BPS = 6000
        /** 预缓冲 10 分钟 */
        const val MINUTES = 10
        /** 0.4.5 开播兜底阈值 */
        const val MIN_READY_SECONDS = 60L
        /** 07:38:01 冻结期间累计写入 */
        const val FROZEN_WRITTEN = 151_249L
        /** 07:38:07 解冻后突发补写后的累计写入 */
        const val RECOVERED_WRITTEN = 306_730L
    }

    private val window = TimeshiftWindow(
        TimeshiftWindow.capacityBytes(MINUTES, BPS),
        BPS
    )

    // ============ 场景 1：容量与日志一致 ============

    @Test
    fun capacityMatchesProductionLog() {
        // 日志：容量=4320000字节 窗口=720秒
        assertEquals(4_320_000L, window.capacityBytes)
        assertEquals(720L, window.capacityBytes / BPS)
    }

    // ============ 场景 2：重放冻结，检验 0.4.5 兜底是否够用 ============

    @Test
    fun frozenPrebufferSecondsMatchLog() {
        // 日志写入位置换算出的音频长度
        assertEquals(25L, FROZEN_WRITTEN / BPS)
        assertEquals(51L, RECOVERED_WRITTEN / BPS)
        // 冻结与解冻瞬间都不足以支撑延迟流
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(FROZEN_WRITTEN / BPS, MIN_READY_SECONDS))
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(RECOVERED_WRITTEN / BPS, MIN_READY_SECONDS))
    }

    /**
     * 关键回归：冻结后若上游在 07:38:07~07:40:00 恢复正常（6000 B/s），
     * 到点开播时已录 171 秒。0.4.5 的 60 秒阈值会让它启用延迟流并在 07:42:51 耗尽，
     * 0.4.6 改为“预缓冲目标 50%（10 分钟任务=300 秒）”，此时应回退实时流。
     */
    @Test
    fun halfTargetThresholdRejectsPartiallyFilledBuffer() {
        val atStart = RECOVERED_WRITTEN + 120L * BPS // 07:38:07 → 07:40:00 共 120 秒
        val readySeconds = atStart / BPS
        assertEquals(171L, readySeconds)
        // 这份缓冲按 6000 B/s 只能播 171 秒，即 07:42:51 断流
        assertEquals(171L, window.delayMs(atStart, 0L) / 1000L)

        val required = TimeshiftAdequacy.requiredSeconds(MINUTES * 60L, MIN_READY_SECONDS)
        assertEquals(300L, required)
        assertFalse(TimeshiftAdequacy.canUseDelayedStream(readySeconds, required))
        // 只有录满预缓冲目标一半以上才使用延迟流
        assertTrue(TimeshiftAdequacy.canUseDelayedStream(300L, required))
        assertTrue(TimeshiftAdequacy.canUseDelayedStream(MINUTES * 60L, required))
    }

    // ============ 场景 3：慢速滴流上游是否会触发“速率过低”重连 ============

    /**
     * 0.4.3 日志里没有“预缓冲上游速率过低…强制重连”，
     * 说明监控本身有效（真实滴流会触发），缺日志是因为冻结期间根本没有读到数据。
     */
    @Test
    fun trickleUpstreamTriggersRateReconnect() {
        val monitor = UpstreamRateMonitor()
        var nowMs = 0L
        var written = 0L
        var reconnects = 0
        while (nowMs < 480_000L) {
            nowMs += 5_000L
            val chunk = (314L * 5).toInt() // 约 314 B/s，对应日志 8 分钟 151KB
            written += chunk
            monitor.onBytes(chunk, nowMs)
            if (monitor.shouldReconnect(nowMs, BPS)) reconnects++
        }
        // 8 分钟内平均 314 B/s，低于阈值 max(1000, 6000/10)=1000 B/s，应反复要求重连
        assertTrue("滴流上游应被判为异常，实际重连次数=$reconnects", reconnects >= 6)
        // 与日志 151,249 字节同量级
        assertTrue(written in 140_000L..160_000L)
    }

    // ============ 场景 4：发送节流的实时性 ============

    /** 按 6000 B/s 发送 10 分钟音频，应耗时约 600 秒；码率估偏大会导致“快放” */
    @Test
    fun pacingKeepsRealtimeAndRevealsBitrateError() {
        val audioBytes = MINUTES * 60L * BPS
        val realtime = simulateServing(audioBytes, BPS)
        val misEstimated = simulateServing(audioBytes, 9_168) // 实测突发速率误当码率

        // 与实际码率一致时，发送耗时≈音频时长
        assertTrue("实时发送耗时应接近 600 秒，实际 ${realtime}ms", realtime in 595_000L..605_000L)
        // 码率估大 1.5 倍时，600 秒音频只需约 392 秒发完 → 播放端会提前耗尽
        assertTrue("误用 9168 B/s 应明显快于实时，实际 ${misEstimated}ms", misEstimated < 420_000L)
    }

    /** 发送端按 PacingThrottle 节流，返回发完指定字节所需毫秒数 */
    private fun simulateServing(totalBytes: Long, bytesPerSecond: Int): Long {
        val throttle = PacingThrottle(bytesPerSecond)
        val chunk = 3_000 // 与 serve() 中 max(1024, bps/2) 同量级
        var nowMs = 0L
        var sent = 0L
        while (sent < totalBytes) {
            val wait = throttle.delayMs(nowMs)
            nowMs += wait
            val n = min(chunk.toLong(), totalBytes - sent).toInt()
            throttle.onSent(n, nowMs)
            sent += n
        }
        return nowMs
    }

    // ============ 场景 5：环形回绕与落后跳读 ============

    /** 录制超过窗口后，落后的客户端应被校正到最早可读位置，且跨环读写不越界 */
    @Test
    fun wrapAroundAndSkipWhenClientFallsBehind() {
        val written = window.capacityBytes + 600_000L // 比窗口多录 100 秒
        val oldest = window.oldestPosition(written)
        assertEquals(600_000L, oldest)
        assertEquals(600_000L, window.normalizeRead(0L, written))
        assertEquals(window.capacityBytes, window.available(written, oldest))
        // 跨环分片：单次连续可读不超过文件尾
        val offset = window.fileOffset(oldest)
        val contiguous = window.contiguousBytes(oldest, 8_192)
        assertTrue(offset + contiguous <= window.capacityBytes)
        // 落后到窗口边界时，可读量就是整个窗口：720 秒
        assertEquals(720L, window.delayMs(written, oldest) / 1000L)
    }
}
