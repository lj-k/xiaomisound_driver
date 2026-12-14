package com.radio.xiaomiapp.player

import kotlin.math.max
import kotlin.math.min

/**
 * 定时预缓冲窗口计算：固定容量环形缓冲的位置换算。
 * 位置为从 0 开始的绝对字节量，文件内偏移按容量取模回绕。
 * 版本：0.01
 */
class TimeshiftWindow(
    val capacityBytes: Long,
    val bytesPerSecond: Int
) {

    companion object {
        /** 窗口最短时长（分钟），避免用户设置过小导致延迟流毫无缓冲余地 */
        const val MIN_MINUTES = 3
        /** 窗口最长时长（分钟），限制磁盘占用 */
        const val MAX_MINUTES = 90
        /** 在用户设定时长之外额外保留的余量（分钟），用于吸收上游抖动 */
        const val MARGIN_MINUTES = 2

        /** 按分钟与码率换算环形缓冲容量（字节） */
        fun capacityBytes(minutes: Int, bytesPerSecond: Int): Long {
            val totalMinutes = (minutes + MARGIN_MINUTES).coerceIn(MIN_MINUTES, MAX_MINUTES)
            return totalMinutes.toLong() * 60L * max(1, bytesPerSecond).toLong()
        }
    }

    /** 窗口内最早可读位置：写入位置减去容量，且不小于 0 */
    fun oldestPosition(writePosition: Long): Long = max(0L, writePosition - capacityBytes)

    /** 当前可读字节数 */
    fun available(writePosition: Long, readPosition: Long): Long =
        max(0L, writePosition - readPosition)

    /** 读取位置校正：落后超出窗口时跳到最早可读位置 */
    fun normalizeRead(readPosition: Long, writePosition: Long): Long =
        max(readPosition, oldestPosition(writePosition))

    /** 绝对位置换算为文件内偏移（环形回绕） */
    fun fileOffset(position: Long): Long {
        if (capacityBytes <= 0L) return 0L
        val offset = position % capacityBytes
        return if (offset < 0L) offset + capacityBytes else offset
    }

    /** 从当前位置到文件尾的连续字节数，超过即回绕，需要分段读写 */
    fun contiguousBytes(position: Long, maxBytes: Int): Int {
        val remain = capacityBytes - fileOffset(position)
        return min(maxBytes.toLong(), remain).coerceAtLeast(0L).toInt()
    }

    /** 读落后于写入的延迟毫秒数 */
    fun delayMs(writePosition: Long, readPosition: Long): Long =
        available(writePosition, readPosition) * 1000L / max(1, bytesPerSecond).toLong()
}
