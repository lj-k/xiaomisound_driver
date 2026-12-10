package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.NetworkUtils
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
 * 版本：0.1.5
 */
class TimeshiftRelay(private val context: Context) {

    companion object {
        private const val TAG = "TimeshiftRelay"
        private const val DEFAULT_BYTES_PER_SECOND = 16_000 // 约 128kbps
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val token = UUID.randomUUID().toString().replace("-", "")

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var recordJob: Job? = null
    private var file: File? = null
    private var writeRaf: RandomAccessFile? = null
    private var readRaf: RandomAccessFile? = null

    @Volatile private var writePosition: Long = 0L
    @Volatile private var bytesPerSecond: Int = DEFAULT_BYTES_PER_SECOND
    @Volatile private var contentType: String = "audio/mpeg"
    @Volatile private var running: Boolean = false
    @Volatile private var failed: Boolean = false
    @Volatile private var generation: Int = 0

    var port: Int = 0
        private set

    val isReady: Boolean
        get() = running && !failed && writePosition > 0

    fun start(upstreamUrl: String, bitrateKbps: Int): Boolean {
        stop()
        return runCatching {
            val ip = NetworkUtils.localIpv4() ?: throw IllegalStateException("无局域网地址")
            val temp = File(context.cacheDir, "timeshift-${System.currentTimeMillis()}.buf")
            file = temp
            writeRaf = RandomAccessFile(temp, "rw").apply { setLength(0) }
            readRaf = RandomAccessFile(temp, "r")
            bytesPerSecond = if (bitrateKbps > 0) max(4_000, bitrateKbps * 1000 / 8)
            else DEFAULT_BYTES_PER_SECOND
            val socket = ServerSocket(0, 2, InetAddress.getByName(ip))
            serverSocket = socket
            port = socket.localPort
            running = true
            failed = false
            generation++
            recordJob = scope.launch { recordLoop(upstreamUrl, generation) }
            acceptJob = scope.launch { acceptLoop(socket, generation) }
            AppLog.i(TAG, "预缓冲启动 $ip:$port rate=${bytesPerSecond}B/s")
            true
        }.onFailure {
            AppLog.e(TAG, "预缓冲启动失败", it)
            stop()
        }.getOrDefault(false)
    }

    /** 供 ExoPlayer / DLNA 拉取的延迟流地址 */
    fun streamUrl(): String? {
        if (!isReady) return null
        val ip = NetworkUtils.localIpv4() ?: return null
        return "http://$ip:$port/timeshift/$token"
    }

    fun stop() {
        running = false
        generation++
        runCatching { serverSocket?.close() }
        acceptJob?.cancel()
        recordJob?.cancel()
        serverSocket = null
        runCatching { writeRaf?.close() }
        runCatching { readRaf?.close() }
        writeRaf = null
        readRaf = null
        file?.delete()
        file = null
        writePosition = 0
        AppLog.i(TAG, "预缓冲已停止")
    }

    private suspend fun recordLoop(upstreamUrl: String, gen: Int) {
        val request = Request.Builder()
            .url(upstreamUrl)
            .header("User-Agent", "XiaomiRadio/0.1.5")
            .header("Icy-MetaData", "0")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    failed = true
                    AppLog.w(TAG, "上游 HTTP ${response.code}")
                    return
                }
                contentType = response.header("Content-Type") ?: "audio/mpeg"
                val body = response.body ?: run { failed = true; return }
                val input = BufferedInputStream(body.byteStream())
                val buffer = ByteArray(16 * 1024)
                var lastRateUpdate = System.currentTimeMillis()
                var bytesSinceRate = 0L
                while (running && gen == generation && scope.isActive) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    synchronized(this) {
                        writeRaf?.seek(writePosition)
                        writeRaf?.write(buffer, 0, read)
                        writePosition += read
                    }
                    bytesSinceRate += read
                    val now = System.currentTimeMillis()
                    if (now - lastRateUpdate >= 3000) {
                        val measured = (bytesSinceRate * 1000 / max(1, now - lastRateUpdate)).toInt()
                        if (measured > 4000) bytesPerSecond = measured
                        lastRateUpdate = now
                        bytesSinceRate = 0
                    }
                }
            }
        } catch (e: Exception) {
            if (running && gen == generation) {
                failed = true
                AppLog.w(TAG, "预缓冲录制中断: ${e.message}")
            }
        }
    }

    private suspend fun acceptLoop(socket: ServerSocket, gen: Int) {
        while (running && gen == generation && scope.isActive) {
            val connection = runCatching { socket.accept() }.getOrNull() ?: continue
            scope.launch { serve(connection, gen) }
        }
    }

    private suspend fun serve(socket: Socket, gen: Int) {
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
            var readPosition = 0L
            var sent = 0L
            val start = System.currentTimeMillis()
            val buffer = ByteArray(8 * 1024)
            while (running && gen == generation && !socket.isClosed) {
                val available = writePosition - readPosition
                if (available <= 0) {
                    delay(120)
                    continue
                }
                val toRead = min(buffer.size.toLong(), available).toInt()
                val n = synchronized(this) {
                    raf.seek(readPosition)
                    raf.read(buffer, 0, toRead)
                }
                if (n <= 0) { delay(80); continue }
                output.write(buffer, 0, n)
                output.flush()
                readPosition += n
                sent += n
                // 按实时码率节流，保持 preloadMinutes 的延迟
                val targetElapsed = sent * 1000 / max(4000, bytesPerSecond)
                val sleep = targetElapsed - (System.currentTimeMillis() - start)
                if (sleep > 20) delay(sleep)
            }
        } catch (e: Exception) {
            if (running && gen == generation) AppLog.w(TAG, "预缓冲客户端断开: ${e.message}")
        } finally {
            runCatching { socket.close() }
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
