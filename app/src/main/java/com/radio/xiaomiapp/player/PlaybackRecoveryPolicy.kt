package com.radio.xiaomiapp.player

/**
 * 播放恢复策略：预缓冲断流重连退避与播放卡顿检测，均为纯 Kotlin 逻辑便于单测。
 * 0.3.5：BUFFERING 状态下若播放位置仍在前进，视为实际在播放，不累计缓冲超时。
 * 0.3.7：新增小米妙播矩阵连接重试策略 MiPlayRetryPolicy。
 * 版本：0.3.7
 */
object ReconnectBackoff {

    private val DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 10_000L)

    /** attempt 从 1 开始：1s, 2s, 4s, 8s, 10s，之后上限 10s */
    fun delayMs(attempt: Int): Long {
        val index = (attempt - 1).coerceIn(0, DELAYS_MS.size - 1)
        return DELAYS_MS[index]
    }
}

/**
 * 卡顿/停滞检测：BUFFERING 持续过久或 PLAYING 位置长时间不前进时给出恢复信号。
 * 调用方需传入单调递增时钟（SystemClock.elapsedRealtime 或测试假时钟）。
 */
class StallDetector(
    private val bufferingTimeoutMs: Long = 45_000,
    private val frozenTimeoutMs: Long = 60_000
) {

    /** BUFFERING 起始时间，-1 表示未记录 */
    private var bufferingSince: Long = -1L

    /** PLAYING 状态下的位置基准时间，-1 表示未记录 */
    private var frozenSince: Long = -1L

    /** 上一次已知的播放位置，-1 表示未知 */
    private var lastPosition: Long = -1L

    private var playingInitialized: Boolean = false

    fun reset() {
        bufferingSince = -1L
        frozenSince = -1L
        lastPosition = -1L
        playingInitialized = false
    }

    /** nowMs 使用 SystemClock.elapsedRealtime 或测试假时钟；positionMs 为播放位置，未知时传 -1 */
    fun shouldRecover(
        nowMs: Long,
        status: PlayerStateHolder.Status,
        positionMs: Long
    ): Boolean {
        if (status != PlayerStateHolder.Status.PLAYING &&
            status != PlayerStateHolder.Status.BUFFERING
        ) {
            reset()
            return false
        }
        return if (status == PlayerStateHolder.Status.BUFFERING) {
            checkBuffering(nowMs, positionMs)
        } else {
            checkPlaying(nowMs, positionMs)
        }
    }

    private fun checkBuffering(nowMs: Long, positionMs: Long): Boolean {
        // 缓冲阶段以位置是否前进为准：位置仍在前进说明实际在播放，重新开始缓冲计时
        if (positionMs >= 0L && lastPosition >= 0L && positionMs != lastPosition) {
            lastPosition = positionMs
            bufferingSince = nowMs
            playingInitialized = false
            frozenSince = -1L
            return false
        }
        // 只记录位置基准，不参与冻结计时
        lastPosition = positionMs
        playingInitialized = false
        frozenSince = -1L
        if (bufferingSince < 0L) {
            bufferingSince = nowMs
            return false
        }
        if (nowMs - bufferingSince >= bufferingTimeoutMs) {
            // 返回 true 后重新计时，避免每次调用都重复上报
            bufferingSince = nowMs
            return true
        }
        return false
    }

    private fun checkPlaying(nowMs: Long, positionMs: Long): Boolean {
        bufferingSince = -1L
        if (!playingInitialized) {
            playingInitialized = true
            frozenSince = nowMs
            lastPosition = positionMs
            return false
        }
        if (positionMs < 0) {
            // 位置未知时视为“无证据”，不累积冻结计时，避免误重启
            lastPosition = -1L
            frozenSince = nowMs
            return false
        }
        if (positionMs != lastPosition) {
            // 位置变化（前进或用户拖动）都视为有进展
            lastPosition = positionMs
            frozenSince = nowMs
            return false
        }
        if (nowMs - frozenSince >= frozenTimeoutMs) {
            frozenSince = nowMs
            return true
        }
        return false
    }
}

/**
 * 自动恢复预算：冷却时间 + 滚动窗口次数限制，纯逻辑便于单测。
 */
class StallRecoveryBudget(
    private val cooldownMs: Long = 60_000L,
    private val windowMs: Long = 15 * 60_000L,
    private val maxRecoveries: Int = 2
) {

    enum class Decision { ALLOW, COOLDOWN, EXHAUSTED }

    private var windowStartMs: Long = -1L
    private var lastRecoveryMs: Long = -1L
    private var recoveries: Int = 0

    val used: Int get() = recoveries

    fun reset() {
        windowStartMs = -1L
        lastRecoveryMs = -1L
        recoveries = 0
    }

    fun decide(nowMs: Long): Decision {
        if (lastRecoveryMs >= 0L && nowMs - lastRecoveryMs < cooldownMs) return Decision.COOLDOWN
        if (windowStartMs < 0L || nowMs - windowStartMs >= windowMs) {
            windowStartMs = nowMs
            recoveries = 0
        }
        if (recoveries >= maxRecoveries) return Decision.EXHAUSTED
        recoveries++
        lastRecoveryMs = nowMs
        return Decision.ALLOW
    }
}

/**
 * 小米妙播矩阵连接重试策略：矩阵首次建链常因 Broken pipe、RTSP 握手中断等瞬时故障失败，
 * 允许短间隔重试，纯逻辑便于单测。
 */
object MiPlayRetryPolicy {

    /** 最大尝试次数（含首次） */
    const val MAX_ATTEMPTS = 3

    /** 第 attempt 次尝试前的等待：1→0ms（立即尝试），2→2000ms，3→3000ms，其它→3000ms */
    fun delayBeforeAttemptMs(attempt: Int): Long = when (attempt) {
        1 -> 0L
        2 -> 2_000L
        else -> 3_000L
    }

    /** 第 attempt 次失败后是否还有下一次尝试 */
    fun shouldRetry(attempt: Int): Boolean = attempt < MAX_ATTEMPTS
}
