package com.radio.xiaomiapp.casting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 妙播实时 PCM 队列：满时丢最旧、绝不阻塞，并统计丢帧。
 * 版本：0.01
 */
class PcmRealtimeQueueTest {

    @Test
    fun offerKeepsOrderWhenSpaceEnough() {
        val queue = PcmRealtimeQueue(capacityBytes = 16)
        assertTrue(queue.offer(ByteArray(4) { 1 }))
        assertTrue(queue.offer(ByteArray(4) { 2 }))
        assertEquals(8, queue.stats().queuedBytes)
        assertEquals(1.toByte(), queue.poll()?.first())
        assertEquals(2.toByte(), queue.poll()?.first())
        assertNull(queue.poll())
    }

    @Test
    fun offerDropsOldestWhenFull() {
        val queue = PcmRealtimeQueue(capacityBytes = 8)
        assertTrue(queue.offer(ByteArray(4) { 1 }))
        assertTrue(queue.offer(ByteArray(4) { 2 }))
        // 队列已满，再写一块应丢掉最旧的 1
        assertTrue(queue.offer(ByteArray(4) { 3 }))
        val stats = queue.stats()
        assertEquals(8, stats.queuedBytes)
        assertEquals(4, stats.droppedBytes.toInt())
        assertEquals(1, stats.droppedBlocks.toInt())
        assertEquals(2.toByte(), queue.poll()?.first())
        assertEquals(3.toByte(), queue.poll()?.first())
    }

    @Test
    fun blockLargerThanCapacityIsRejected() {
        val queue = PcmRealtimeQueue(capacityBytes = 8)
        assertFalse(queue.offer(ByteArray(8) { 9 }))
        val stats = queue.stats()
        assertEquals(0, stats.queuedBytes)
        assertEquals(8, stats.droppedBytes.toInt())
        assertNull(queue.poll())
    }

    @Test
    fun emptyOfferIsIgnored() {
        val queue = PcmRealtimeQueue(capacityBytes = 8)
        assertFalse(queue.offer(ByteArray(0)))
        assertEquals(0, queue.stats().queuedBytes)
        assertEquals(0L, queue.stats().droppedBytes)
    }

    @Test
    fun peakDepthTracksHighWaterMark() {
        val queue = PcmRealtimeQueue(capacityBytes = 32)
        queue.offer(ByteArray(8))
        queue.offer(ByteArray(16))
        assertEquals(24, queue.stats().maxQueuedBytes)
        queue.poll()
        queue.poll()
        assertEquals(24, queue.stats().maxQueuedBytes)
        queue.reset()
        assertEquals(0, queue.stats().maxQueuedBytes)
    }
}
