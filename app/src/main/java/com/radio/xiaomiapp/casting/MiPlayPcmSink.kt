package com.radio.xiaomiapp.casting

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.PlaybackBufferPolicy
import com.suitius.dlnacast.audio.MiPlayPcmBus
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 从 ExoPlayer 的 TeeAudioProcessor 接收 48kHz/16bit PCM，
 * 转换为立体声后交给独立线程推给 MiPlay 会话缓冲。
 *
 * 0.4.8：写入改为“先入有界队列、后台线程搬运”。会话缓冲只有 4 帧（约 100ms）
 * 且会阻塞等待，如果直接在 ExoPlayer 音频线程里写，音箱侧一慢就会把播放卡死；
 * 现在队列满时丢最旧数据，并统计丢帧与阻塞时长，供日志定位。
 * 0.4.9：改为“延迟优先”——队列扩到 60 秒，只有真的塞满才丢最旧，
 * 短时网络/音箱抖动只增加延迟，不丢音、不中断；日志输出排队延迟。
 * 0.4.10：队列容量不再硬编码，改由用户设置的“预缓冲时长 N 分钟”推导（见 PlaybackBufferPolicy）。
 * 版本：0.4.10
 */
class MiPlayPcmSink(
    /** 队列容量（字节），由预缓冲时长决定 */
    private val queueCapacityBytes: Int =
        PlaybackBufferPolicy.queueCapacityBytes(PlaybackBufferPolicy.DEFAULT_MINUTES)
) : androidx.media3.exoplayer.audio.TeeAudioProcessor.AudioBufferSink {

    companion object {
        private const val TAG = "MiPlayPcmSink"
        /** 排队延迟超过该值时在统计日志里标注 */
        private const val LARGE_DELAY_MS = 20_000L
        /** 搬运线程空转等待 */
        private const val IDLE_SLEEP_MS = 5L
        /** 统计日志间隔 */
        private const val STATS_INTERVAL_MS = 30_000L
    }

    private val queue = PcmRealtimeQueue(queueCapacityBytes)
    private val running = AtomicBoolean(true)
    private val sentBytes = AtomicLong(0)
    private val blockedCount = AtomicLong(0)
    private val blockedMs = AtomicLong(0)
    private val maxBlockedMs = AtomicLong(0)

    @Volatile
    private var lastBlockedLogAtMs: Long = 0L

    @Volatile
    private var channelCount: Int = 2

    private val worker = Thread({ drainLoop() }, "MiPlayPcmSink").apply {
        isDaemon = true
        priority = Thread.NORM_PRIORITY + 1
        start()
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.channelCount = channelCount
    }

    /** ExoPlayer 音频线程：只做入队，绝不阻塞 */
    override fun handleBuffer(buffer: ByteBuffer) {
        if (!buffer.hasRemaining()) return
        val copy = ByteArray(buffer.remaining())
        buffer.duplicate().get(copy)
        val stereo = when {
            channelCount <= 1 -> monoToStereo(copy)
            channelCount > 2 -> firstTwoChannels(copy)
            else -> copy
        }
        queue.offer(stereo)
    }

    /** 单行统计，供播放侧日志引用 */
    fun statsLine(): String {
        val stats = queue.stats()
        val delayMs = stats.queuedBytes * 1000L / PlaybackBufferPolicy.BYTES_PER_SECOND
        return "排队=${stats.queuedBytes}B(≈${delayMs / 1000}s，峰值 ${stats.maxQueuedBytes}B，" +
            "容量=${queueCapacityBytes}B/≈${queueCapacityBytes / PlaybackBufferPolicy.BYTES_PER_SECOND}s) " +
            "已推=${sentBytes.get()}B 丢帧=${stats.droppedBlocks}块/${stats.droppedBytes}B " +
            "阻塞=${blockedCount.get()}次/累计${blockedMs.get()}ms/最长${maxBlockedMs.get()}ms"
    }

    fun release() {
        if (!running.compareAndSet(true, false)) return
        runCatching { worker.join(500) }
        AppLog.i(TAG, "[输出] 妙播 PCM 停止：${statsLine()}")
        queue.reset()
    }

    private fun drainLoop() {
        var lastStatsAt = System.currentTimeMillis()
        while (running.get()) {
            val chunk = queue.poll()
            if (chunk == null) {
                Thread.sleep(IDLE_SLEEP_MS)
            } else {
                val startMs = System.currentTimeMillis()
                // 这里可能阻塞（会话缓冲 4 帧），但阻塞的是搬运线程，不是 ExoPlayer
                runCatching { MiPlayPcmBus.offerPcm(chunk) }
                val cost = System.currentTimeMillis() - startMs
                sentBytes.addAndGet(chunk.size.toLong())
                if (cost >= 100L) {
                    blockedCount.incrementAndGet()
                    blockedMs.addAndGet(cost)
                    maxBlockedMs.accumulateAndGet(cost) { a, b -> maxOf(a, b) }
                    val now = System.currentTimeMillis()
                    if (now - lastBlockedLogAtMs >= 10_000L) {
                        lastBlockedLogAtMs = now
                        AppLog.w(
                            TAG,
                            "[输出] 妙播推流阻塞 ${cost}ms（音箱侧收流变慢）${statsLine()}"
                        )
                    }
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastStatsAt >= STATS_INTERVAL_MS) {
                lastStatsAt = now
                val delayMs =
                    queue.stats().queuedBytes * 1000L / PlaybackBufferPolicy.BYTES_PER_SECOND
                if (delayMs >= LARGE_DELAY_MS) {
                    // 延迟优先：只要没塞满 60 秒就不丢音，这里只提示音箱侧持续偏慢
                    AppLog.w(
                        TAG,
                        "[输出] 妙播排队延迟 ${delayMs / 1000}s（音箱/网络偏慢，按延迟优先策略不丢音）${statsLine()}"
                    )
                } else {
                    AppLog.i(TAG, "[输出] 妙播 PCM 统计：${statsLine()}")
                }
            }
        }
    }

    private fun monoToStereo(mono: ByteArray): ByteArray {
        val out = ByteArray(mono.size * 2)
        var src = 0
        var dst = 0
        while (src + 1 < mono.size) {
            out[dst] = mono[src]
            out[dst + 1] = mono[src + 1]
            out[dst + 2] = mono[src]
            out[dst + 3] = mono[src + 1]
            src += 2
            dst += 4
        }
        return out
    }

    private fun firstTwoChannels(multi: ByteArray): ByteArray {
        val frameBytes = channelCount * 2
        if (frameBytes <= 4) return multi
        val frames = multi.size / frameBytes
        val out = ByteArray(frames * 4)
        var src = 0
        var dst = 0
        repeat(frames) {
            out[dst] = multi[src]
            out[dst + 1] = multi[src + 1]
            out[dst + 2] = multi[src + 2]
            out[dst + 3] = multi[src + 3]
            src += frameBytes
            dst += 4
        }
        return out
    }
}
