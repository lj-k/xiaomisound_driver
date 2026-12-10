package com.radio.xiaomiapp.discovery

import com.radio.xiaomiapp.core.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * SSDP 发现（UPnP MediaRenderer / 根设备 / 全部设备）
 * 版本：0.1.4
 */
class SsdpDiscovery {

    companion object {
        private const val TAG = "SsdpDiscovery"
        private const val SSDP_HOST = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private val SEARCH_TARGETS = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "upnp:rootdevice",
            "ssdp:all"
        )
    }

    data class SsdpResponse(
        val location: String,
        val usn: String?,
        val server: String?,
        val searchTarget: String?
    )

    suspend fun discover(timeoutMs: Long = 3000): List<SsdpResponse> = withContext(Dispatchers.IO) {
        val results = LinkedHashMap<String, SsdpResponse>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = 800
                reuseAddress = true
                broadcast = true
            }
            val group = InetAddress.getByName(SSDP_HOST)
            fun searchRequest(target: String): ByteArray = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("HOST: $SSDP_HOST:$SSDP_PORT\r\n")
                append("MAN: \"ssdp:discover\"\r\n")
                append("MX: 2\r\n")
                append("ST: $target\r\n")
                append("USER-AGENT: XiaomiRadio/0.1.4 Android/UPnP1.1\r\n")
                append("\r\n")
            }.toByteArray(Charsets.UTF_8)

            // 多 ST 搜索：部分小米设备只响应 rootdevice/ssdp:all，不响应 MediaRenderer
            repeat(2) { round ->
                SEARCH_TARGETS.forEach { target ->
                    runCatching {
                        val request = searchRequest(target)
                        socket.send(DatagramPacket(request, request.size, group, SSDP_PORT))
                    }.onFailure { AppLog.w(TAG, "发送 M-SEARCH 失败 target=$target", it) }
                    kotlinx.coroutines.delay(180)
                }
                AppLog.d(TAG, "已发送 M-SEARCH 轮次 #${round + 1}")
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val text = String(buffer, 0, packet.length, Charsets.UTF_8)
                    val parsed = parseResponse(text) ?: continue
                    if (parsed.location.isNotBlank()) {
                        results[parsed.location] = parsed
                        AppLog.i(TAG, "发现设备 location=${parsed.location}")
                    }
                } catch (_: SocketTimeoutException) {
                    // 继续等待直到总超时
                } catch (e: Exception) {
                    AppLog.w(TAG, "接收 SSDP 响应异常", e)
                    break
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "SSDP 发现失败", e)
        } finally {
            runCatching { socket?.close() }
        }
        results.values.toList()
    }

    private fun parseResponse(text: String): SsdpResponse? {
        val headers = mutableMapOf<String, String>()
        text.lineSequence().drop(1).forEach { line ->
            val index = line.indexOf(':')
            if (index > 0) {
                headers[line.substring(0, index).trim().uppercase()] =
                    line.substring(index + 1).trim()
            }
        }
        val location = headers["LOCATION"] ?: headers["Location"] ?: return null
        return SsdpResponse(
            location = location,
            usn = headers["USN"],
            server = headers["SERVER"],
            searchTarget = headers["ST"]
        )
    }
}
