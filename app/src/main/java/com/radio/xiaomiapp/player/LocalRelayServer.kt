package com.radio.xiaomiapp.player

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 局域网 HTTP 音频中继：把上游流以本机 WiFi 地址转发给音箱拉取。
 * 0.3.0：支持多个 DLNA 音箱同时拉流（矩阵播放），每个连接独立上游。
 * 版本：0.3.0
 */
class LocalRelayServer {

    companion object {
        private const val TAG = "LocalRelay"
        private const val MAX_CLIENTS = 8
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    private var generation: Int = 0

    private val clients = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<Socket, Boolean>()
    )

    /** 启动中继，失败返回 false（无 WiFi / 端口占用） */
    fun start(): Boolean {
        if (running) return true
        val ip = NetworkUtils.localIpv4()
        if (ip == null) {
            AppLog.w(TAG, "无局域网 IPv4，无法启动中继")
            return false
        }
        return runCatching {
            val socket = ServerSocket(0, MAX_CLIENTS, InetAddress.getByName(ip))
            serverSocket = socket
            port = socket.localPort
            generation++
            running = true
            acceptJob = scope.launch { acceptLoop(socket, generation) }
            AppLog.i(TAG, "中继服务已启动，绑定 $ip:$port")
            true
        }.onFailure {
            AppLog.e(TAG, "中继服务启动失败", it)
        }.getOrDefault(false)
    }

    fun stop() {
        running = false
        generation++
        clients.forEach { runCatching { it.close() } }
        clients.clear()
        runCatching { serverSocket?.close() }
        acceptJob?.cancel()
        serverSocket = null
        AppLog.i(TAG, "中继服务已停止")
    }

    /** 生成供音箱拉取的本地 URL */
    fun localStreamUrl(originalUrl: String): String? {
        if (!running) return null
        val ip = NetworkUtils.localIpv4() ?: return null
        val encoded = URLEncoder.encode(originalUrl, "UTF-8")
        return "http://$ip:$port/stream/$token?u=$encoded"
    }

    private suspend fun acceptLoop(socket: ServerSocket, gen: Int) {
        while (scope.isActive && running && generation == gen) {
            val connection = runCatching { socket.accept() }.getOrNull() ?: continue
            if (clients.size >= MAX_CLIENTS) {
                AppLog.w(TAG, "中继连接数已达上限 $MAX_CLIENTS，拒绝新连接")
                runCatching { connection.close() }
                continue
            }
            clients += connection
            scope.launch {
                try {
                    handle(connection, gen)
                } catch (e: Exception) {
                    AppLog.w(TAG, "中继连接处理异常: ${e.message}")
                } finally {
                    clients -= connection
                    runCatching { connection.close() }
                }
            }
        }
    }

    private fun handle(socket: Socket, gen: Int) {
        socket.soTimeout = 10000
        val input = BufferedInputStream(socket.getInputStream())
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val target = parts[1]

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val index = line.indexOf(':')
            if (index > 0) headers[line.substring(0, index).trim().lowercase()] =
                line.substring(index + 1).trim()
        }

        if (!target.startsWith("/stream/$token")) {
            writeSimple(socket.getOutputStream(), 404, "Not Found")
            return
        }
        val urlIndex = target.indexOf("?u=")
        val upstreamUrl = if (urlIndex >= 0) {
            URLDecoder.decode(target.substring(urlIndex + 3), "UTF-8")
        } else null
        if (upstreamUrl.isNullOrBlank()) {
            writeSimple(socket.getOutputStream(), 400, "Missing url")
            return
        }
        if (method.equals("HEAD", true)) {
            val headRequest = Request.Builder()
                .url(upstreamUrl)
                .header("User-Agent", "XiaomiRadio/0.1.0")
                .head()
                .build()
            client.newCall(headRequest).execute().use { response ->
                val output = socket.getOutputStream()
                val type = response.header("Content-Type") ?: "audio/mpeg"
                val length = response.header("Content-Length")
                val range = response.header("Accept-Ranges") ?: "bytes"
                val header = buildString {
                    append("HTTP/1.1 ").append(if (response.isSuccessful) "200 OK" else "502 Bad Gateway").append("\r\n")
                    append("Content-Type: ").append(type).append("\r\n")
                    append("Accept-Ranges: ").append(range).append("\r\n")
                    if (length != null) append("Content-Length: ").append(length).append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(header.toByteArray(Charsets.UTF_8))
                output.flush()
            }
            return
        }

        AppLog.i(TAG, "音箱拉流: $upstreamUrl")
        val builder = Request.Builder()
            .url(upstreamUrl)
            .header("User-Agent", "XiaomiRadio/0.1.0")
            .header("Icy-MetaData", "0")
        headers["range"]?.let { builder.header("Range", it) }

        client.newCall(builder.build()).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful) {
                AppLog.w(TAG, "上游返回 HTTP ${response.code}")
                writeSimple(socket.getOutputStream(), 502, "Upstream ${response.code}")
                return
            }
            if (body == null) {
                writeSimple(socket.getOutputStream(), 502, "Empty upstream")
                return
            }
            val output = socket.getOutputStream()
            val contentType = response.header("Content-Type") ?: body.contentType()?.toString()
            val acceptRanges = response.header("Accept-Ranges")
            val icyName = response.header("icy-name")
            val contentRange = response.header("Content-Range")
            val contentLength = body.contentLength()

            val status = if (response.code == 206) "206 Partial Content" else "200 OK"
            val header = buildString {
                append("HTTP/1.1 ").append(status).append("\r\n")
                append("Content-Type: ").append(contentType ?: "audio/mpeg").append("\r\n")
                append("Connection: close\r\n")
                append("Cache-Control: no-cache, no-store\r\n")
                append("Accept-Ranges: ").append(acceptRanges ?: "bytes").append("\r\n")
                if (contentRange != null) append("Content-Range: ").append(contentRange).append("\r\n")
                if (contentLength > 0 && response.code == 206) {
                    append("Content-Length: ").append(contentLength).append("\r\n")
                }
                if (!icyName.isNullOrBlank()) append("icy-name: ").append(icyName).append("\r\n")
                append("\r\n")
            }
            output.write(header.toByteArray(Charsets.UTF_8))
            output.flush()

            val buffer = ByteArray(16 * 1024)
            var lastFlush = System.currentTimeMillis()
            while (running && generation == gen && !socket.isClosed) {
                val read = body.byteStream().read(buffer)
                if (read < 0) break
                if (read == 0) continue
                output.write(buffer, 0, read)
                val now = System.currentTimeMillis()
                if (now - lastFlush > 200) {
                    output.flush()
                    lastFlush = now
                }
            }
            runCatching { output.flush() }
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

    private fun writeSimple(output: OutputStream, code: Int, text: String) {
        runCatching {
            val body = text.toByteArray()
            output.write(
                ("HTTP/1.1 $code $text\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n")
                    .toByteArray()
            )
            output.write(body)
            output.flush()
        }
    }
}
