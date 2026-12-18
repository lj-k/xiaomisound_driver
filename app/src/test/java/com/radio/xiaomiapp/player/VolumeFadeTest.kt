package com.radio.xiaomiapp.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音量渐进线性计算单元测试
 * 版本：0.01
 */
class VolumeFadeTest {

    @Test
    fun stepMsIsHalfSecond() {
        assertEquals(500L, VolumeFade.STEP_MS)
    }

    @Test
    fun elapsedZero_returnsSilence() {
        assertEquals(0, VolumeFade.volumeAt(80, 0L, 10_000L))
    }

    @Test
    fun negativeElapsed_returnsSilence() {
        assertEquals(0, VolumeFade.volumeAt(80, -1_500L, 10_000L))
    }

    @Test
    fun halfElapsed_returnsHalfTarget() {
        assertEquals(30, VolumeFade.volumeAt(60, 5_000L, 10_000L))
    }

    @Test
    fun quarterElapsed_returnsQuarterTarget() {
        assertEquals(15, VolumeFade.volumeAt(60, 2_500L, 10_000L))
    }

    @Test
    fun elapsedAtDuration_returnsTarget() {
        assertEquals(80, VolumeFade.volumeAt(80, 10_000L, 10_000L))
    }

    @Test
    fun elapsedBeyondDuration_returnsTarget() {
        assertEquals(80, VolumeFade.volumeAt(80, 25_000L, 10_000L))
    }

    @Test
    fun zeroDuration_returnsTarget() {
        assertEquals(80, VolumeFade.volumeAt(80, 0L, 0L))
        assertEquals(80, VolumeFade.volumeAt(80, 5_000L, -1L))
    }

    @Test
    fun zeroTarget_returnsZero() {
        assertEquals(0, VolumeFade.volumeAt(0, 5_000L, 10_000L))
        assertEquals(0, VolumeFade.volumeAt(0, 10_000L, 10_000L))
        assertEquals(0, VolumeFade.volumeAt(0, 0L, 0L))
    }

    @Test
    fun targetBeyondRange_isClamped() {
        assertEquals(100, VolumeFade.volumeAt(300, 10_000L, 10_000L))
    }

    @Test
    fun resultNeverExceedsTargetOrDropsBelowZero() {
        val target = 51
        val duration = 3_000L
        var elapsed = -1_000L
        while (elapsed <= duration + 2_000L) {
            val volume = VolumeFade.volumeAt(target, elapsed, duration)
            assertTrue("elapsed=$elapsed volume=$volume", volume in 0..target)
            elapsed += 100L
        }
    }
}
