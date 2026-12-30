package com.radio.xiaomiapp.casting

/**
 * 实时 PCM 队列：写端（ExoPlayer 音频线程）永不阻塞，队列满时丢最旧数据。
 *
 * MiPlay 会话侧的 [com.suitius.dlnacast.audio.PcmFrameBuffer] 只留 4 帧（约 100ms）且
 * preserveFrameSequence=true 时会阻塞等待，一旦音箱侧收流变慢（锁屏后 Wi-Fi 省电、
 * 音箱 TCP 缓冲吃满），背压会直接卡住 ExoPlayer 的音频渲染线程：播放位置停止前进、
 * 本地又是静音分流，表现就是“突然没声音，解锁后才恢复”。
 * 这里用容量有限的丢帧队列把两者解耦：宁可丢几十毫秒音频，也不让整条链路停住。
 * 版本：0.01
 */
class PcmRealtimeQueue(
    private val capacityBytes: Int
) {

    data class Stats(
        val queuedBytes: Int,
        val maxQueuedBytes: Int,
        val droppedBytes: Long,
        val droppedBlocks: Long
    )

    private val queue = ArrayDeque<ByteArray>()
    private var queuedBytes = 0
    private var maxQueuedBytes = 0
    private var droppedBytes = 0L
    private var droppedBlocks = 0L

    /** 入队；队列不足时先丢最旧数据。返回是否整块保留 */
    @Synchronized
    fun offer(pcm: ByteArray): Boolean {
        if (pcm.isEmpty()) return false
        if (pcm.size >= capacityBytes) {
            droppedBytes += pcm.size
            droppedBlocks++
            return false
        }
        while (queuedBytes + pcm.size > capacityBytes && queue.isNotEmpty()) {
            val removed = queue.removeFirst()
            queuedBytes -= removed.size
            droppedBytes += removed.size
            droppedBlocks++
        }
        queue.addLast(pcm)
        queuedBytes += pcm.size
        if (queuedBytes > maxQueuedBytes) maxQueuedBytes = queuedBytes
        return true
    }

    /** 取最早的一块；空队列返回 null（不阻塞） */
    @Synchronized
    fun poll(): ByteArray? {
        val head = queue.removeFirstOrNull() ?: return null
        queuedBytes -= head.size
        return head
    }

    @Synchronized
    fun stats(): Stats = Stats(queuedBytes, maxQueuedBytes, droppedBytes, droppedBlocks)

    @Synchronized
    fun reset() {
        queue.clear()
        queuedBytes = 0
        maxQueuedBytes = 0
        droppedBytes = 0L
        droppedBlocks = 0L
    }
}
