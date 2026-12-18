package com.radio.xiaomiapp.player

/**
 * 音量渐进（定时开播淡入）的纯逻辑计算，便于单元测试。
 * 版本：0.01
 */
object VolumeFade {

    /** 渐进步进间隔（毫秒） */
    const val STEP_MS = 500L

    /**
     * 线性渐进：elapsed<=0 → 0；elapsed>=duration 或 duration<=0 → target；
     * 其余按比例取整，结果始终落在 0..target 之间。
     */
    fun volumeAt(target: Int, elapsedMs: Long, durationMs: Long): Int {
        val safeTarget = target.coerceIn(0, 100)
        if (durationMs <= 0L) return safeTarget
        if (elapsedMs <= 0L) return 0
        if (elapsedMs >= durationMs) return safeTarget
        val value = safeTarget.toLong() * elapsedMs / durationMs
        return value.coerceIn(0L, safeTarget.toLong()).toInt()
    }
}
