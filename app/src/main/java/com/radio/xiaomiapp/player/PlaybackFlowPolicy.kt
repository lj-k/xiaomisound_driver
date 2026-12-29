package com.radio.xiaomiapp.player

import kotlin.math.max

/**
 * 播放数据流策略：延迟流发送节流、上游速率监控与引擎就绪后的状态判定，
 * 均为纯 Kotlin 逻辑便于单测。
 * 0.4.5：新增 TimeshiftAdequacy，判定预缓冲数据是否够用（不足则改走实时流）。
 * 0.4.6：TimeshiftAdequacy 改为按预缓冲目标 50% 计算；新增 BitrateSmoother 抑制突发导致的码率高估。
 * 版本：0.4.6
 */

/**
 * 发送节流：按目标码率均匀发送，把时间片切成不超过 maxSleepMs 的小等待，
 * 避免一次性长睡导致客户端读超时断开。
 */
class PacingThrottle(
    private val bytesPerSecond: Int,
    private val maxSleepMs: Long = 500L
) {

    /** 下一次允许发送的时间点，-1 表示尚未发送过 */
    private var nextSendAtMs: Long = -1L

    /** 距离下一次可发送还需等待的毫秒数，限定在 0..maxSleepMs */
    fun delayMs(nowMs: Long): Long {
        if (nextSendAtMs < 0L) return 0L
        return (nextSendAtMs - nowMs).coerceIn(0L, maxSleepMs)
    }

    /** 累计本次发送占用的时间，推进下一次可发送时间点 */
    fun onSent(bytes: Int, nowMs: Long) {
        val base = max(nextSendAtMs, nowMs)
        nextSendAtMs = base + bytes * 1000L / max(1, bytesPerSecond).toLong()
    }

    fun reset() {
        nextSendAtMs = -1L
    }
}

/**
 * 上游速率监控：窗口内平均速率持续过低时要求重连。
 * 用于识别“缓慢滴流”的上游（数据不断但远低于名义码率，读超时不会触发）。
 */
class UpstreamRateMonitor(
    private val windowMs: Long = 60_000L,
    private val minBytesPerSecond: Long = 1_000L
) {

    /** 窗口起始时间，-1 表示窗口未开始 */
    private var windowStartMs: Long = -1L

    /** 窗口内累计字节数 */
    private var windowBytes: Long = 0L

    fun onBytes(count: Int, nowMs: Long) {
        if (count <= 0) return
        if (windowStartMs < 0L) windowStartMs = nowMs
        windowBytes += count
    }

    /** 当前窗口的平均速率；无数据返回 0 */
    fun measuredBytesPerSecond(nowMs: Long): Long {
        if (windowStartMs < 0L) return 0L
        val elapsed = nowMs - windowStartMs
        if (elapsed <= 0L) return 0L
        return windowBytes * 1000L / elapsed
    }

    /** 窗口满且平均速率低于阈值时返回 true 并重置窗口，否则滚动窗口 */
    fun shouldReconnect(nowMs: Long, nominalBytesPerSecond: Int): Boolean {
        if (windowStartMs < 0L) return false
        val elapsed = nowMs - windowStartMs
        if (elapsed < windowMs) return false
        val measured = if (elapsed > 0L) windowBytes * 1000L / elapsed else 0L
        // 阈值只用于识别“滴流”连接：取绝对值 1KB/s 与名义码率 1/10 的较大者，
        // 避免低码率电台被误判为异常而反复重连
        val threshold = max(minBytesPerSecond, nominalBytesPerSecond / 10L)
        if (measured < threshold) {
            reset()
            return true
        }
        windowStartMs = nowMs
        windowBytes = 0L
        return false
    }

    fun reset() {
        windowStartMs = -1L
        windowBytes = 0L
    }
}

/**
 * 引擎建立完成后的播放状态：以播放器真实状态为准，避免把已 READY 的播放覆盖回缓冲。
 */
object PlaybackStatusResolver {

    fun resolve(appDecodeStarted: Boolean, playerReady: Boolean): PlayerStateHolder.Status {
        if (!appDecodeStarted) return PlayerStateHolder.Status.PLAYING
        return if (playerReady) PlayerStateHolder.Status.PLAYING else PlayerStateHolder.Status.BUFFERING
    }
}

/**
 * 延迟流可用性判定：预缓冲被系统冻结时可能只剩几十秒数据，
 * 直接喂延迟流会“开播即缓冲中”，因此不足下限时改用实时流。
 */
object TimeshiftAdequacy {

    /**
     * 使用延迟流所需的最少已录秒数：取“预缓冲目标的 50%”与下限 60 秒的较大者。
     * 例：10 分钟预缓冲要求 300 秒；2 分钟预缓冲仍只要求 60 秒。
     */
    fun requiredSeconds(targetSeconds: Long, minSeconds: Long = 60L): Long =
        max(minSeconds, targetSeconds / 2)

    fun canUseDelayedStream(bufferedSeconds: Long, minSeconds: Long): Boolean =
        bufferedSeconds >= minSeconds
}

/**
 * 发送节流码率平滑：录制侧每 3 秒的实测速率会被服务器突发抬高，
 * 直接覆盖会让延迟流“快放”、提前耗尽。这里按窗口实测值限幅逼近，
 * 单次最多变化 maxStepPercent%，并忽略低于下限的读数。
 */
class BitrateSmoother(
    initialBytesPerSecond: Int,
    private val minBytesPerSecond: Int = 4_000,
    private val maxStepPercent: Int = 20
) {

    private var current: Int = initialBytesPerSecond

    val bytesPerSecond: Int
        get() = current

    /** 用一次窗口实测值更新码率，返回限幅后的新码率 */
    fun next(measuredBytesPerSecond: Int): Int {
        if (measuredBytesPerSecond <= minBytesPerSecond) return current
        val lower = max(minBytesPerSecond, current * (100 - maxStepPercent) / 100)
        val upper = current * (100 + maxStepPercent) / 100
        current = measuredBytesPerSecond.coerceIn(lower, upper)
        return current
    }

    fun reset(initialBytesPerSecond: Int) {
        current = initialBytesPerSecond
    }
}
