package com.radio.xiaomiapp.core.util

/**
 * 缓冲队列长度的唯一口径：以用户设置的“预缓冲时长 N 分钟”为准。
 *
 * 0.4.10：此前 ExoPlayer 缓冲（15~60 秒）与妙播 PCM 队列（60 秒）都是硬编码，
 * 与定时任务里设置的预缓冲分钟数脱节。现在两者都由 [PlaybackBufferPolicy] 按 N 推导：
 * - 内容缓冲：定时任务提前 N 分钟录制，磁盘延迟流即 N 分钟；
 * - ExoPlayer 缓冲上限：N 分钟（少于 15 秒时按 15 秒保底）；
 * - 妙播 PCM 推流队列：N 分钟（保底 30 秒，内存保护上限 10 分钟）。
 *
 * 手动播放不额外等待，队列从空开始按实际收流情况增长，不会拖慢起播。
 * 版本：0.4.10
 */
object PlaybackBufferPolicy {

    /** 48kHz/16bit/立体声每秒字节数 */
    const val BYTES_PER_SECOND = 48_000 * 2 * 2

    /** 与定时任务“预缓冲（分钟）”默认值保持一致 */
    const val DEFAULT_MINUTES = 2

    /** 预缓冲分钟数允许范围上限 */
    const val MAX_MINUTES = 60

    /** PCM 推流队列内存保护上限（分钟），60 分钟会占约 691MB，不可全放内存 */
    const val MAX_QUEUE_MINUTES = 10

    /** PCM 推流队列保底（秒），预缓冲设为 0 时仍需吸收收发抖动 */
    const val MIN_QUEUE_SECONDS = 30

    /** ExoPlayer 缓冲下限（毫秒），预缓冲设为 0 时的保底 */
    const val BASE_MIN_BUFFER_MS = 15_000

    /** 起播所需缓冲（毫秒）：手动播放要立刻出声，不能等满 N 分钟 */
    const val BUFFER_FOR_PLAYBACK_MS = 2_000

    /** 卡顿后重新起播所需缓冲（毫秒） */
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000

    /** 归一化预缓冲分钟数，0~60 */
    fun normalizeMinutes(minutes: Int): Int = minutes.coerceIn(0, MAX_MINUTES)

    /** PCM 推流队列秒数：按 N 分钟，保底 30 秒，内存上限 10 分钟 */
    fun queueSeconds(minutes: Int): Int {
        val raw = normalizeMinutes(minutes) * 60
        return raw.coerceIn(MIN_QUEUE_SECONDS, MAX_QUEUE_MINUTES * 60)
    }

    /** PCM 推流队列容量（字节） */
    fun queueCapacityBytes(minutes: Int): Int = queueSeconds(minutes) * BYTES_PER_SECOND

    /** ExoPlayer 最大缓冲（毫秒）：N 分钟，保底 15 秒 */
    fun maxBufferMs(minutes: Int): Int =
        maxOf(BASE_MIN_BUFFER_MS, normalizeMinutes(minutes) * 60_000)

    /** ExoPlayer 最小缓冲（毫秒）：不超过最大缓冲 */
    fun minBufferMs(minutes: Int): Int = minOf(BASE_MIN_BUFFER_MS, maxBufferMs(minutes))

    /** 单行说明，供播放日志引用 */
    fun summary(minutes: Int): String {
        val n = normalizeMinutes(minutes)
        return "预缓冲=${n}分钟 队列=${queueSeconds(n)}s(${queueCapacityBytes(n)}B) " +
            "ExoPlayer缓冲=${minBufferMs(n)}~${maxBufferMs(n)}ms"
    }
}
