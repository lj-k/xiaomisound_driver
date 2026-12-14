package com.radio.xiaomiapp.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 预缓冲环形窗口单元测试：容量换算、回绕偏移与延迟计算
 * 版本：0.01
 */
class TimeshiftWindowTest {

    private fun window(minutes: Int = 10, bytesPerSecond: Int = 1_000): TimeshiftWindow {
        val capacity = TimeshiftWindow.capacityBytes(minutes, bytesPerSecond)
        return TimeshiftWindow(capacity, bytesPerSecond)
    }

    // ============ capacityBytes ============

    @Test
    fun capacityBytes_normal_usesMinutesPlusMargin() {
        // 10 分钟 + 2 分钟余量 = 12 分钟
        assertEquals(12 * 60 * 16_000L, TimeshiftWindow.capacityBytes(10, 16_000))
        assertEquals(32 * 60 * 16_000L, TimeshiftWindow.capacityBytes(30, 16_000))
    }

    @Test
    fun capacityBytes_belowMin_clampsToThreeMinutes() {
        assertEquals(3 * 60 * 1_000L, TimeshiftWindow.capacityBytes(0, 1_000))
        assertEquals(3 * 60 * 1_000L, TimeshiftWindow.capacityBytes(-5, 1_000))
        // 1 + 2 = 3 分钟，正好等于下限
        assertEquals(3 * 60 * 1_000L, TimeshiftWindow.capacityBytes(1, 1_000))
    }

    @Test
    fun capacityBytes_aboveMax_clampsToNinetyMinutes() {
        assertEquals(90 * 60 * 1_000L, TimeshiftWindow.capacityBytes(88, 1_000))
        assertEquals(90 * 60 * 1_000L, TimeshiftWindow.capacityBytes(120, 1_000))
    }

    @Test
    fun capacityBytes_includesTwoMinutesMargin() {
        // 余量按容量公式叠加：设定 20 分钟 -> 22 个码率单位，比设定 18 分钟多出 2 个单位
        assertEquals(22 * 60 * 8_000L, TimeshiftWindow.capacityBytes(20, 8_000))
        assertEquals(
            TimeshiftWindow.MARGIN_MINUTES * 60 * 8_000L,
            TimeshiftWindow.capacityBytes(20, 8_000) - TimeshiftWindow.capacityBytes(18, 8_000)
        )
        // 上限边界内余量始终生效，不会因为 clamp 抹掉
        assertEquals(
            (18 + TimeshiftWindow.MARGIN_MINUTES) * 60 * 8_000L,
            TimeshiftWindow.capacityBytes(18, 8_000)
        )
    }

    // ============ oldestPosition ============

    @Test
    fun oldestPosition_notFull_isZero() {
        val w = TimeshiftWindow(3_000L, 1_000)
        assertEquals(3_000L, w.capacityBytes)
        assertEquals(0L, w.oldestPosition(0))
        assertEquals(0L, w.oldestPosition(2_999))
    }

    @Test
    fun oldestPosition_exactlyFull_isZero() {
        val w = TimeshiftWindow(3_000L, 1_000)
        assertEquals(0L, w.oldestPosition(3_000))
    }

    @Test
    fun oldestPosition_overflow_movesForward() {
        val w = TimeshiftWindow(3_000L, 1_000)
        assertEquals(500L, w.oldestPosition(3_500))
        assertEquals(7_000L, w.oldestPosition(10_000))
    }

    // ============ available / normalizeRead ============

    @Test
    fun available_readBehindWrite_returnsDifference() {
        val w = window()
        assertEquals(600L, w.available(1_000, 400))
        assertEquals(1_000L, w.available(1_000, 0))
    }

    @Test
    fun available_readAheadOfWrite_isClampedToZero() {
        val w = window()
        // 异常情况：读取位置超过写入位置时不得为负数
        assertEquals(0L, w.available(400, 1_000))
        assertEquals(0L, w.available(0, 0))
    }

    @Test
    fun normalizeRead_withinWindow_keepsReadPosition() {
        val w = TimeshiftWindow(3_000L, 1_000)
        assertEquals(400L, w.normalizeRead(400, 1_000))
        assertEquals(1_000L, w.normalizeRead(1_000, 1_000))
    }

    @Test
    fun normalizeRead_behindOldest_jumpsToOldest() {
        val w = TimeshiftWindow(3_000L, 1_000)
        // 写入 10_000 字节后最早可读为 7_000，落后的 0 应被校正
        assertEquals(7_000L, w.normalizeRead(0, 10_000))
        assertEquals(8_200L, w.normalizeRead(8_200, 10_000))
    }

    @Test
    fun normalizeRead_readAhead_isKept() {
        val w = TimeshiftWindow(3_000L, 1_000)
        // 读取位置超前（异常）时保持不变，交由 available 判定为 0
        assertEquals(5_000L, w.normalizeRead(5_000, 1_000))
    }

    // ============ fileOffset / contiguousBytes ============

    @Test
    fun fileOffset_wrapsAtCapacity() {
        val w = TimeshiftWindow(1_000L, 100)
        assertEquals(0L, w.fileOffset(0))
        assertEquals(999L, w.fileOffset(999))
        assertEquals(0L, w.fileOffset(1_000))
        assertEquals(500L, w.fileOffset(1_500))
        assertEquals(250L, w.fileOffset(2_250))
    }

    @Test
    fun contiguousBytes_tailOfFileIsLimited() {
        val w = TimeshiftWindow(1_000L, 100)
        // 文件尾部只剩 100 字节，需要回绕后继续写
        assertEquals(100, w.contiguousBytes(900, 200))
        assertEquals(50, w.contiguousBytes(950, 200))
        assertEquals(1_000, w.contiguousBytes(0, 2_000))
        assertEquals(200, w.contiguousBytes(0, 200))
    }

    @Test
    fun contiguousBytes_atFileEnd_wrapsToFullCapacity() {
        val w = TimeshiftWindow(1_000L, 100)
        assertEquals(1_000, w.contiguousBytes(1_000, 1_000))
        assertEquals(20, w.contiguousBytes(980, 20))
        assertEquals(20, w.contiguousBytes(980, 500))
    }

    // ============ delayMs ============

    @Test
    fun delayMs_noBacklog_isZero() {
        val w = window()
        assertEquals(0L, w.delayMs(1_000, 1_000))
        assertEquals(0L, w.delayMs(0, 0))
    }

    @Test
    fun delayMs_wholeSeconds() {
        val w = TimeshiftWindow(60_000L, 1_000)
        assertEquals(10_000L, w.delayMs(10_000, 0))
        assertEquals(5_000L, w.delayMs(30_000, 25_000))
    }

    @Test
    fun delayMs_partialSecond_truncates() {
        val w = TimeshiftWindow(60_000L, 16_000)
        // 16000B/s 时 8000 字节 = 0.5 秒
        assertEquals(500L, w.delayMs(8_000, 0))
        assertEquals(333L, TimeshiftWindow(60_000L, 300).delayMs(100, 0))
        // 不足一毫秒时为 0，不得出现除零
        assertEquals(0L, TimeshiftWindow(60_000L, 16_000).delayMs(1, 0))
        assertEquals(0L, TimeshiftWindow(60_000L, 0).delayMs(0, 0))
    }
}
