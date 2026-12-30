package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * 定时预缓冲：提前把上游流持续写入本地文件，并在开始时间以“延迟流”提供给播放器/音箱。
 * 服务端按实时码率发送，使播放端始终落后录制点约 preloadMinutes 分钟。
 * 0.3.2：上游断开或 EOF 后自动重连，缓冲文件已有数据即可用。
 * 0.3.3：固定容量环形缓冲（FIFO），写满覆盖最旧数据；缓冲耗尽且上游长时间无新数据时结束延迟流，
 *        由播放器无缝切换实时流。
 * 0.3.5：发送改为按码率小分片节流（单次等待不超过 500ms），避免长睡导致客户端读超时断开；
 *        录制侧按时测速率识别上游长期低速并强制重连，并周期输出录制统计。
 * 0.4.5：新增每 15 秒一次的预缓冲心跳日志，用相邻心跳的真实间隔识别进程被系统挂起，
 *        并为开播侧提供“已录秒数/实测码率”判断预缓冲是否足够。
 * 0.4.6：码率实测窗口从 3 秒改为 15 秒并按 BitrateSmoother 限幅逼近，
 *        避免服务器突发把发送节流抬高导致延迟流“快放”；暴露预缓冲目标秒数供开播判定。
 * 0.4.9：延迟流耗尽后的等待从 20 秒缩短到 3 秒，尽快结束延迟流让播放器切实时流，
 *        减少“无声等待”；配合延迟优先的播放缓冲，短时抖动不丢音。
 * 版本：0.4.9
 */
class TimeshiftRelay(private val context: Context) {

    companion object {
        private const val TAG = "TimeshiftRelay"
        private const val DEFAULT_BYTES_PER_SECOND = 16_000 // 约 128kbps
        /** 延迟流耗尽后等待上游新数据的最长时间：超时即结束延迟流，让播放器尽快切实时流 */
        private const val STARVE_TIMEOUT_MS = 3_000L
        /** 发送统计日志间隔 */
        private const val STATS_INTERVAL_MS = 30_000L
        /** 录制统计日志间隔 */
        private const val RECORD_STATS_INTERVAL_MS = 60_000L
        /** 码率实测窗口：取 15 秒以摊平服务器突发，避免发送节流被带偏 */
        private const val RATE_WINDOW_MS = 15_000L
        /** 心跳日志间隔：不依赖是否读到数据，用于识别进程被冻结 */
        private const val HEARTBEAT_INTERVAL_MS = 15_000L
        /** 心跳间隔超过该值即认定进程被挂起或调度长期延迟 */
        private const val HEARTBEAT_SUSPEND_MS = 10_000L
        /** 单次发送分片上限，保证发送节奏平滑 */
        private const val MAX_SEND_CHUNK = 8_192
        /** 覆盖丢失日志最小间隔，避免客户端落后时刷屏 */
        private const val OVERWRITE_LOG_INTERVAL_MS = 60_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val token = UUID.randomUUID().toString().replace("-", "")

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    /** accept 失败日志节流：同一错误 10 秒内只记一次，避免刷爆日志 */
    private var lastAcceptErrorAtMs = 0L
    private var recordJob: Job? = null
    private var heartbeatJob: Job? = null
    private var file: File? = null
    private var writeRaf: RandomAccessFile? = null
    private var readRaf: RandomAccessFile? = null
    private val clientSockets = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())

    @Volatile private var writePosition: Long = 0L
    /** 最近一次已读位置，-1 表示当前没有客户端在读取 */
    @Volatile private var lastReadPosition: Long = -1L
    @Volatile private var capacityBytes: Long = 0L
    /** 用户设定的预缓冲目标秒数，用于开播前判断已录数据是否够用 */
    @Volatile private var targetSeconds: Long = 0L
    @Volatile private var window: TimeshiftWindow? = null
    @Volatile private var bytesPerSecond: Int = DEFAULT_BYTES_PER_SECOND
    /** 启动时的名义码率，用于判定上游速率是否过低 */
    @Volatile private var nominalBytesPerSecond: Int = DEFAULT_BYTES_PER_SECOND
    @Volatile private var contentType: String = "audio/mpeg"
    @Volatile private var running: Boolean = false
    @Volatile private var generation: Int = 0
    /** 缓冲耗尽的起始时间，0 表示数据充足 */
    @Volatile private var starvingSince: Long = 0L

    // ===== 诊断计数：随 summary() 一起落盘，便于事后判断链路状态 =====
    /** 上游连接尝试次数 */
    @Volatile private var upstreamAttempts: Int = 0
    /** 上游断流重连次数 */
    @Volatile private var reconnectCount: Int = 0
    /** 心跳间隔异常（进程被挂起/调度延迟）次数 */
    @Volatile private var suspendCount: Int = 0
    /** 环形缓冲覆盖掉、客户端没读到的字节数 */
    @Volatile private var overwrittenBytes: Long = 0L
    /** 客户端接入次数 */
    @Volatile private var clientSessions: Int = 0
    /** 覆盖丢失日志节流时间点，避免落后时每条写入都刷屏 */
    private var lastOverwriteLogAt: Long = 0L

    var port: Int = 0
        private set

    val isReady: Boolean
        get() = running && writePosition > 0

    /** 已录制字节数（环形缓冲下等于累计写入量），供播放侧诊断日志使用 */
    fun bufferedBytes(): Long = writePosition

    /** 已录制内容的音频秒数：按实测/名义码率估算，用于判断预缓冲是否足够 */
    fun bufferedSeconds(): Long = writePosition / max(1, bytesPerSecond.toLong())

    /** 当前用于节流与估算的码率（B/s） */
    fun currentBytesPerSecond(): Int = bytesPerSecond

    /** 用户设定的预缓冲目标秒数（任务配置的分钟数 × 60） */
    fun targetSeconds(): Long = targetSeconds

    /** 单行统计摘要：切换流、停止播放、失败排查时落盘 */
    fun summary(): String =
        "已录=${writePosition}字节(≈${bufferedSeconds()}s) 码率=${bytesPerSecond}B/s " +
            "名义=${nominalBytesPerSecond}B/s 目标=${targetSeconds}s 可用=${availableBytes()}字节 " +
            "上游尝试=$upstreamAttempts 重连=$reconnectCount 挂起=$suspendCount " +
            "客户端=$clientSessions 覆盖丢失=${overwrittenBytes}字节"

    /** 当前延迟秒数：按最近一次已读位置计算；尚无客户端时按已录制量估算 */
    fun delaySeconds(): Long {
        val w = window ?: return 0L
        val read = lastReadPosition.takeIf { it >= 0L } ?: 0L
        return w.delayMs(writePosition, read) / 1000L
    }

    fun start(upstreamUrl: String, bitrateKbps: Int, bufferMinutes: Int): Boolean {
        if (running) stop("重新启动预缓冲")
        return runCatching {
            val ip = NetworkUtils.localIpv4() ?: throw IllegalStateException("无局域网地址")
            bytesPerSecond = if (bitrateKbps > 0) max(4_000, bitrateKbps * 1000 / 8)
            else DEFAULT_BYTES_PER_SECOND
            nominalBytesPerSecond = bytesPerSecond
            val capacity = TimeshiftWindow.capacityBytes(bufferMinutes, bytesPerSecond)
            capacityBytes = capacity
            targetSeconds = bufferMinutes.coerceAtLeast(0) * 60L
            window = TimeshiftWindow(capacity, bytesPerSecond)
            val temp = File(context.cacheDir, "timeshift-${System.currentTimeMillis()}.buf")
            file = temp
            // 环形缓冲：预置固定容量（稀疏文件，按需占用磁盘），写满后回绕覆盖最旧数据
            writeRaf = RandomAccessFile(temp, "rw").apply { setLength(capacity) }
            readRaf = RandomAccessFile(temp, "r")
            val socket = ServerSocket(0, 2, InetAddress.getByName(ip))
            serverSocket = socket
            port = socket.localPort
            running = true
            generation++
            lastReadPosition = -1L
            starvingSince = 0L
            upstreamAttempts = 0
            reconnectCount = 0
            suspendCount = 0
            overwrittenBytes = 0L
            clientSessions = 0
            recordJob = scope.launch { recordLoop(upstreamUrl, generation) }
            acceptJob = scope.launch { acceptLoop(socket, generation) }
            heartbeatJob = scope.launch { heartbeatLoop(generation) }
            AppLog.i(
                TAG,
                "[预缓冲] 启动 $ip:$port 上游=$upstreamUrl 名义码率=${bytesPerSecond}B/s " +
                    "目标=${targetSeconds}秒 容量=${capacity}字节 " +
                    "窗口=${capacity / max(1, bytesPerSecond.toLong())}秒"
            )
            true
        }.onFailure {
            AppLog.e(TAG, "[预缓冲] 启动失败", it)
            stop("启动异常")
        }.getOrDefault(false)
    }

    /** 供 ExoPlayer / DLNA 拉取的延迟流地址 */
    fun streamUrl(): String? {
        if (!isReady) return null
        val ip = NetworkUtils.localIpv4() ?: return null
        return "http://$ip:$port/timeshift/$token"
    }

    fun stop(reason: String = "调用方停止") {
        // 先取统计快照：下面会把写入位置/窗口/目标全部清零
        val finalSummary = summary()
        running = false
        generation++
        runCatching { serverSocket?.close() }
        acceptJob?.cancel()
        recordJob?.cancel()
        heartbeatJob?.cancel()
        heartbeatJob = null
        serverSocket = null
        // 关闭所有已建立的客户端连接，解除 serve 中阻塞的写操作
        val pending = synchronized(clientSockets) { clientSockets.toList() }
        pending.forEach { runCatching { it.close() } }
        clientSockets.clear()
        synchronized(this) {
            runCatching { writeRaf?.close() }
            runCatching { readRaf?.close() }
            writeRaf = null
            readRaf = null
            writePosition = 0
            lastReadPosition = -1L
            capacityBytes = 0
            targetSeconds = 0L
            window = null
            starvingSince = 0L
        }
        file?.delete()
        file = null
        port = 0
        AppLog.i(TAG, "[预缓冲] 已停止（原因=$reason）统计：$finalSummary")
    }

    /**
     * 外层重连循环：正常 EOF、HTTP 错误、网络异常都进入指数退避重连，
     * 只要缓冲文件里已有数据，延迟播放仍然可用。
     */
    private suspend fun recordLoop(upstreamUrl: String, gen: Int) {
        val request = Request.Builder()
            .url(upstreamUrl)
            .header("User-Agent", "XiaomiRadio/0.3.5")
            .header("Icy-MetaData", "0")
            .build()
        var attempt = 0
        while (running && gen == generation && scope.isActive) {
            var gotData = false
            var reason = "上游流结束"
            upstreamAttempts++
            val connectStartMs = System.currentTimeMillis()
            AppLog.i(
                TAG,
                "[预缓冲] 上游连接 #$upstreamAttempts 开始（第 ${attempt + 1} 次尝试）url=$upstreamUrl"
            )
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        reason = "上游 HTTP ${response.code}"
                        AppLog.w(TAG, "[预缓冲] 上游拒绝：HTTP ${response.code} 耗时=${System.currentTimeMillis() - connectStartMs}ms")
                    } else {
                        contentType = response.header("Content-Type") ?: "audio/mpeg"
                        val body = response.body
                        if (body == null) {
                            reason = "上游响应为空"
                        } else {
                            val input = BufferedInputStream(body.byteStream())
                            val buffer = ByteArray(16 * 1024)
                            // 码率按 15 秒窗口平滑：服务器突发（一次吐出十几秒缓冲）会把
                            // 3 秒窗口的实测值抬高到 1.5 倍，直接覆盖会让延迟流快放、提前耗尽
                            var rateWindowStart = System.currentTimeMillis()
                            var bytesInWindow = 0L
                            val smoother = BitrateSmoother(bytesPerSecond)
                            // 本次连接的上游速率监控：识别“缓慢滴流”的上游
                            val rateMonitor = UpstreamRateMonitor()
                            var lastStatsMs = rateWindowStart
                            var segmentBytes = 0L
                            var firstByteLogged = false
                            while (running && gen == generation && scope.isActive) {
                                val read = input.read(buffer)
                                if (read < 0) {
                                    reason = "上游流结束"
                                    break
                                }
                                if (read == 0) continue
                                gotData = true
                                if (!firstByteLogged) {
                                    firstByteLogged = true
                                    AppLog.i(
                                        TAG,
                                        "[预缓冲] 上游连接 #$upstreamAttempts 成功：状态=${response.code} " +
                                            "类型=$contentType 首字节=${System.currentTimeMillis() - connectStartMs}ms" +
                                            " 首块=${read}字节"
                                    )
                                }
                                synchronized(this) { writeRing(buffer, read) }
                                bytesInWindow += read
                                segmentBytes += read
                                val now = System.currentTimeMillis()
                                rateMonitor.onBytes(read, now)
                                if (now - rateWindowStart >= RATE_WINDOW_MS) {
                                    val elapsed = max(1L, now - rateWindowStart)
                                    val measured = (bytesInWindow * 1000 / elapsed).toInt()
                                    val updated = smoother.next(measured)
                                    if (updated != bytesPerSecond) {
                                        AppLog.i(
                                            TAG,
                                            "[预缓冲] 码率更新 ${bytesPerSecond} → $updated B/s" +
                                                "（${elapsed}ms 实测 $measured）"
                                        )
                                        bytesPerSecond = updated
                                        // 容量在会话内固定，仅更新码率用于延迟估算与发送节流
                                        window = TimeshiftWindow(capacityBytes, updated)
                                    }
                                    rateWindowStart = now
                                    bytesInWindow = 0L
                                }
                                val windowRate = rateMonitor.measuredBytesPerSecond(now)
                                if (rateMonitor.shouldReconnect(now, nominalBytesPerSecond)) {
                                    reason = "预缓冲上游速率过低（实测 $windowRate B/s，" +
                                        "名义 $nominalBytesPerSecond B/s），强制重连"
                                    AppLog.w(TAG, "[预缓冲] $reason")
                                    break
                                }
                                if (now - lastStatsMs >= RECORD_STATS_INTERVAL_MS) {
                                    AppLog.i(
                                        TAG,
                                        "[预缓冲] 录制统计：本段 $segmentBytes 字节，实测 $windowRate B/s，" +
                                            "写入位置=$writePosition，窗口可用=${availableBytes()} 字节，" +
                                            "已录≈${bufferedSeconds()}s/${targetSeconds}s"
                                    )
                                    lastStatsMs = now
                                    segmentBytes = 0L
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reason = e.message ?: e.javaClass.simpleName
            }
            if (gotData) attempt = 0
            if (!running || gen != generation) break
            attempt++
            reconnectCount++
            val wait = ReconnectBackoff.delayMs(attempt)
            AppLog.w(
                TAG,
                "[预缓冲] 录制中断（$reason），${wait}ms 后第 $attempt 次重连" +
                    "（写入位置=$writePosition，可用=${availableBytes()} 字节，" +
                    "累计重连=$reconnectCount）"
            )
            delay(wait)
        }
    }

    /**
     * 预缓冲心跳：不依赖“是否读到数据”，每 15 秒输出一次写入进度。
     * 相邻心跳的真实间隔明显大于设定间隔时，说明进程被系统挂起（后台冻结/深度省电）
     * 或线程长期得不到调度——这正是锁屏预缓冲攒不到数据的典型特征。
     */
    private suspend fun heartbeatLoop(gen: Int) {
        var lastAtMs = System.currentTimeMillis()
        var lastBytes = 0L
        while (running && gen == generation && scope.isActive) {
            delay(HEARTBEAT_INTERVAL_MS)
            if (!running || gen != generation) break
            val now = System.currentTimeMillis()
            val gap = now - lastAtMs
            val bytes = writePosition
            val delta = bytes - lastBytes
            val rate = if (gap > 0) delta * 1000 / gap else 0L
            val summary = "[预缓冲] 心跳：写入位置=$bytes 本轮 $delta 字节 实测 $rate B/s " +
                "可用=${availableBytes()} 字节 已录≈${bufferedSeconds()}s/${targetSeconds}s " +
                "（码率 ${bytesPerSecond}B/s）"
            val extra = gap - HEARTBEAT_INTERVAL_MS
            if (extra > HEARTBEAT_SUSPEND_MS) {
                suspendCount++
                AppLog.w(
                    TAG,
                    "$summary；心跳间隔=${gap}ms，比设定多出 ${extra}ms，" +
                        "进程被系统挂起或调度严重延迟（累计 $suspendCount 次）"
                )
            } else {
                AppLog.i(TAG, "$summary 心跳间隔=${gap}ms")
            }
            lastAtMs = now
            lastBytes = bytes
        }
    }

    /** 环形写入：按文件内偏移分段，写满回绕覆盖最旧数据。调用方需持有 this 锁。 */
    private fun writeRing(buffer: ByteArray, length: Int) {
        val raf = writeRaf ?: return
        val w = window ?: return
        // 环形缓冲写满后会覆盖最旧数据：客户端读位置若落后，这部分音频就永久丢了，
        // 必须落盘，否则只会表现为“声音跳了一段”
        val read = lastReadPosition
        if (read >= 0L) {
            val covered = writePosition + length - w.capacityBytes - read
            if (covered > 0L) {
                overwrittenBytes += covered
                val now = System.currentTimeMillis()
                if (now - lastOverwriteLogAt >= OVERWRITE_LOG_INTERVAL_MS) {
                    lastOverwriteLogAt = now
                    AppLog.w(
                        TAG,
                        "[预缓冲] 环形缓冲写满，覆盖未读数据 ${covered} 字节" +
                            "（客户端落后过多，累计丢失=${overwrittenBytes} 字节）"
                    )
                }
            }
        }
        var written = 0
        while (written < length) {
            val position = writePosition + written
            val chunk = min(w.contiguousBytes(position, length - written), length - written)
            if (chunk <= 0) break
            raf.seek(w.fileOffset(position))
            raf.write(buffer, written, chunk)
            written += chunk
        }
        writePosition += written
    }

    private fun availableBytes(): Long {
        val w = window ?: return 0L
        val read = lastReadPosition.takeIf { it >= 0L } ?: writePosition
        return w.available(writePosition, read)
    }

    private suspend fun acceptLoop(socket: ServerSocket, gen: Int) {
        while (running && gen == generation && scope.isActive) {
            val connection = try {
                socket.accept()
            } catch (e: Exception) {
                if (!running || gen != generation) break
                // 监听 socket 已关闭说明 relay 正在停止，直接退出，不再空转刷日志
                if (socket.isClosed ||
                    (e is java.net.SocketException && e.message?.contains("Socket closed") == true)
                ) {
                    AppLog.i(TAG, "预缓冲监听已关闭，退出 accept 循环")
                    break
                }
                val now = System.currentTimeMillis()
                if (now - lastAcceptErrorAtMs >= 10_000) {
                    lastAcceptErrorAtMs = now
                    AppLog.w(TAG, "预缓冲监听异常：${e.message}（同类错误 10 秒内只记一次）")
                }
                delay(500)
                continue
            }
            clientSockets += connection
            scope.launch { serve(connection, gen) }
        }
    }

    private suspend fun serve(socket: Socket, gen: Int) {
        var sent = 0L
        var reason = "连接关闭"
        val startAtMs = System.currentTimeMillis()
        try {
            socket.soTimeout = 10_000
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input) ?: return
            val target = requestLine.split(" ").getOrNull(1) ?: return
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
            }
            if (!target.startsWith("/timeshift/$token")) {
                socket.getOutputStream().write(
                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                )
                return
            }

            val output = socket.getOutputStream()
            output.write(
                buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(contentType).append("\r\n")
                    append("Cache-Control: no-cache, no-store\r\n")
                    append("Accept-Ranges: none\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray()
            )
            output.flush()

            val raf = readRaf ?: return
            // 从窗口内最早的可读数据开始，保证延迟流与已录制内容衔接
            var readPosition = window?.normalizeRead(0L, writePosition) ?: 0L
            lastReadPosition = readPosition
            clientSessions++
            AppLog.i(
                TAG,
                "[预缓冲] 客户端 #$clientSessions 接入：读取位置=$readPosition " +
                    "可读=${window?.available(writePosition, readPosition) ?: 0L} 字节 " +
                    "延迟=${delaySeconds()} 秒 类型=$contentType"
            )
            val start = System.currentTimeMillis()
            var lastStats = start
            var sentAtStats = 0L
            var chunkAtStats = 0
            val buffer = ByteArray(8 * 1024)
            // 每个连接独立的发送节流：按码率均匀发送，单次等待不超过 500ms
            val throttle = PacingThrottle(bytesPerSecond)
            while (running && gen == generation && !socket.isClosed) {
                val loopNow = System.currentTimeMillis()
                val wait = throttle.delayMs(loopNow)
                if (wait > 0) delay(wait)
                val w = window ?: run { reason = "缓冲已释放"; break }
                // 落后超出窗口时跳到最早数据，避免播放已覆盖的内容
                val normalized = w.normalizeRead(readPosition, writePosition)
                if (normalized != readPosition) {
                    AppLog.w(
                        TAG,
                        "[预缓冲] 客户端落后超出窗口，跳至最早数据（跳过 ${normalized - readPosition} 字节）"
                    )
                    readPosition = normalized
                    lastReadPosition = normalized
                }
                val available = w.available(writePosition, readPosition)
                if (available <= 0L) {
                    val now = System.currentTimeMillis()
                    if (starvingSince == 0L) {
                        starvingSince = now
                        AppLog.w(
                            TAG,
                            "[预缓冲] 数据已用尽，等待上游新数据" +
                                "（已发送 $sent 字节，写入位置=$writePosition）"
                        )
                    } else if (now - starvingSince >= STARVE_TIMEOUT_MS) {
                        reason = "缓冲耗尽且上游无新数据"
                        AppLog.w(
                            TAG,
                            "[预缓冲] 已用尽且上游 ${STARVE_TIMEOUT_MS / 1000} 秒无新数据，结束延迟流" +
                                "（已发送 $sent 字节）"
                        )
                        break
                    }
                    delay(120)
                    continue
                }
                starvingSince = 0L
                val toRead = min(
                    min(buffer.size.toLong(), available),
                    max(1024, bytesPerSecond / 2).toLong().coerceAtMost(MAX_SEND_CHUNK.toLong())
                ).toInt()
                val n = synchronized(this) {
                    raf.seek(w.fileOffset(readPosition))
                    raf.read(buffer, 0, min(w.contiguousBytes(readPosition, toRead), toRead))
                }
                if (n <= 0) {
                    delay(80)
                    continue
                }
                output.write(buffer, 0, n)
                output.flush()
                readPosition += n
                lastReadPosition = readPosition
                sent += n
                // 按实时码率节流，保持预缓冲的延迟
                throttle.onSent(n, System.currentTimeMillis())
                chunkAtStats = n
                val now = System.currentTimeMillis()
                if (now - lastStats >= STATS_INTERVAL_MS) {
                    val span = max(1L, now - lastStats)
                    val measuredRate = (sent - sentAtStats) * 1000 / span
                    AppLog.i(
                        TAG,
                        "[预缓冲] 发送统计：已发送 ${sent} 字节（本段 ${sent - sentAtStats}），" +
                            "实测 ${measuredRate} B/s（目标 $bytesPerSecond B/s，分片 $chunkAtStats 字节），" +
                            "可用=${w.available(writePosition, readPosition)} 字节，" +
                            "延迟=${w.delayMs(writePosition, readPosition) / 1000} 秒"
                    )
                    lastStats = now
                    sentAtStats = sent
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reason = e.message ?: e.javaClass.simpleName
            if (running && gen == generation) AppLog.w(TAG, "[预缓冲] 客户端异常：$reason")
        } finally {
            clientSockets -= socket
            runCatching { socket.close() }
            AppLog.i(
                TAG,
                "[预缓冲] 客户端 #$clientSessions 断开：已发送 $sent 字节，原因=$reason，" +
                    "服务时长=${(System.currentTimeMillis() - startAtMs)}ms"
            )
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (builder.isEmpty()) null else builder.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) builder.append(b.toChar())
        }
        return builder.toString()
    }
}
