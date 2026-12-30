package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.util.PlaybackBufferPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缓冲队列长度口径：预缓冲时长 N 分钟 → ExoPlayer 缓冲与妙播队列容量。
 * 版本：0.4.10
 */
class PlaybackBufferPolicyTest {

    @Test
    fun `分钟数归一化到 0 到 60`() {
        assertEquals(0, PlaybackBufferPolicy.normalizeMinutes(-5))
        assertEquals(0, PlaybackBufferPolicy.normalizeMinutes(0))
        assertEquals(10, PlaybackBufferPolicy.normalizeMinutes(10))
        assertEquals(60, PlaybackBufferPolicy.normalizeMinutes(120))
    }

    @Test
    fun `队列秒数按预缓冲时长并保底 30 秒`() {
        assertEquals(30, PlaybackBufferPolicy.queueSeconds(0))
        assertEquals(60, PlaybackBufferPolicy.queueSeconds(1))
        assertEquals(600, PlaybackBufferPolicy.queueSeconds(10))
        // 超过内存上限按 10 分钟收敛
        assertEquals(600, PlaybackBufferPolicy.queueSeconds(60))
    }

    @Test
    fun `队列容量等于秒数乘以每秒字节数`() {
        assertEquals(30 * 192_000, PlaybackBufferPolicy.queueCapacityBytes(0))
        assertEquals(120 * 192_000, PlaybackBufferPolicy.queueCapacityBytes(2))
        assertEquals(600 * 192_000, PlaybackBufferPolicy.queueCapacityBytes(30))
    }

    @Test
    fun `ExoPlayer 最大缓冲按预缓冲时长并保底 15 秒`() {
        assertEquals(15_000, PlaybackBufferPolicy.maxBufferMs(0))
        assertEquals(120_000, PlaybackBufferPolicy.maxBufferMs(2))
        assertEquals(600_000, PlaybackBufferPolicy.maxBufferMs(10))
    }

    @Test
    fun `最小缓冲不超过最大缓冲`() {
        for (minutes in listOf(0, 1, 2, 5, 30, 60)) {
            assertTrue(
                "N=$minutes",
                PlaybackBufferPolicy.minBufferMs(minutes) <= PlaybackBufferPolicy.maxBufferMs(minutes)
            )
        }
    }

    @Test
    fun `起播缓冲不随预缓冲时长增加`() {
        // 手动播放要立刻出声：起播只等 2 秒、重缓冲 3 秒
        assertEquals(2_000, PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(3_000, PlaybackBufferPolicy.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
    }
}
