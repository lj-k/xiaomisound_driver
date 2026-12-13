package com.radio.xiaomiapp.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 批量连接测试并发度。
 * 版本：0.01
 */
class TestConcurrencyTest {

    @Test
    fun permitCount_scalesWithCoresAndMemory() {
        assertEquals(16, TestConcurrency.permitCount(1000, cores = 8, totalMemoryMb = 8192))
        assertEquals(12, TestConcurrency.permitCount(1000, cores = 6, totalMemoryMb = 6144))
        assertEquals(8, TestConcurrency.permitCount(1000, cores = 4, totalMemoryMb = 2048))
        assertEquals(6, TestConcurrency.permitCount(1000, cores = 2, totalMemoryMb = 1024))
        assertEquals(4, TestConcurrency.permitCount(1000, cores = 1, totalMemoryMb = 512))
    }

    @Test
    fun permitCount_neverExceedsTaskCount() {
        assertEquals(3, TestConcurrency.permitCount(3, cores = 8, totalMemoryMb = 8192))
        assertEquals(1, TestConcurrency.permitCount(0, cores = 8, totalMemoryMb = 8192))
        assertEquals(1, TestConcurrency.permitCount(-5, cores = 8, totalMemoryMb = 8192))
    }
}
