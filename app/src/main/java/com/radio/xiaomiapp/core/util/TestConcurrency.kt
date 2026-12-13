package com.radio.xiaomiapp.core.util

/**
 * 批量连接测试并发度：按 CPU 核心数与整机内存计算，兼顾速度与稳定性。
 * 版本：0.01
 */
object TestConcurrency {

    fun permitCount(
        taskCount: Int,
        cores: Int = Runtime.getRuntime().availableProcessors(),
        totalMemoryMb: Int = 2048
    ): Int {
        if (taskCount <= 0) return 1
        val byCpu = when {
            cores >= 8 -> 16
            cores >= 6 -> 12
            cores >= 4 -> 8
            cores >= 2 -> 6
            else -> 4
        }
        val byMemory = when {
            totalMemoryMb >= 6144 -> 16
            totalMemoryMb >= 4096 -> 12
            totalMemoryMb >= 2048 -> 8
            totalMemoryMb >= 1024 -> 6
            else -> 4
        }
        return minOf(byCpu, byMemory, taskCount).coerceAtLeast(1)
    }
}
