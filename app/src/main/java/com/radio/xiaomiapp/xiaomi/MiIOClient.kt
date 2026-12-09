package com.radio.xiaomiapp.xiaomi

import android.util.Log
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * MiIO协议客户端
 * version: 0.0.1
 * 
 * 实现小米IoT设备通信协议，用于控制小爱音箱播放网络音频
 */
class MiIOClient(private val device: SpeakerDevice) {

    companion object {
        private const val TAG = "MiIOClient"
        private const val DEFAULT_PORT = 54321
        private const val TIMEOUT_MS = 5000

        // MiIO Magic Number
        private const val MAGIC = 0x2131

        // AES加密参数
        private const val ALGORITHM = "AES"
        private const val TRANSFORMATION = "AES/CBC/PKCS5Padding"
    }

    private var socket: DatagramSocket? = null
    private var deviceId: Long = 0
    private var serverStamp: Long = 0
    private var token: ByteArray = ByteArray(16)
    private var key: ByteArray = ByteArray(16)
    private var iv: ByteArray = ByteArray(16)

    // AES-SIV hash
    private val hash by lazy {
        val digest = java.security.MessageDigest.getInstance("MD5")
        token?.let { digest.digest(it) }
    }

    init {
        if (device.token.isNotEmpty()) {
            token = hexStringToByteArray(device.token)
            val keyDigest = java.security.MessageDigest.getInstance("MD5")
            key = keyDigest.digest(token)
            val ivDigest = java.security.MessageDigest.getInstance("MD5")
            iv = ivDigest.digest(key + token)
        }
    }

    /**
     * 连接设备（握手）
     */
    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        try {
            socket = DatagramSocket()
            socket?.soTimeout = TIMEOUT_MS

            val address = InetAddress.getByName(device.ipAddress)

            // 发送Hello包
            val helloPacket = createHelloPacket()
            val sendPacket = DatagramPacket(helloPacket, helloPacket.size, address, device.port)
            socket?.send(sendPacket)

            // 接收响应
            val buffer = ByteArray(1024)
            val receivePacket = DatagramPacket(buffer, buffer.size)
            socket?.receive(receivePacket)

            // 解析设备ID
            val response = buffer.copyOf(receivePacket.length)
            if (response.size >= 16) {
                deviceId = ((response[6].toLong() and 0xFF) shl 24) or
                        ((response[7].toLong() and 0xFF) shl 16) or
                        ((response[8].toLong() and 0xFF) shl 8) or
                        (response[9].toLong() and 0xFF)
                Log.i(TAG, "Connected to ${device.name}, deviceId: $deviceId")
                true
            } else {
                Log.e(TAG, "Invalid hello response")
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Connection failed", e)
            false
        }
    }

    /**
     * 断开连接
     */
    fun disconnect() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    /**
     * 通用方法调用
     */
    suspend fun call(method: String, params: List<Any?> = emptyList()): String? =
        withContext(Dispatchers.IO) {
            try {
                if (socket == null && !connect()) return@withContext null

                val response = sendRequest(method, params)
                parseResponse(response)
            } catch (e: Exception) {
                Log.e(TAG, "Method call failed: $method", e)
                null
            }
        }

    /**
     * 播放URL音频（小爱音箱核心功能）
     * 使用 Xiaomi IOT protocol play_url 方法
     */
    suspend fun playUrl(url: String, mediaType: String = "audio/mp3"): Boolean {
        val params = listOf(url, mediaType)
        val result = call("play_url", params)
        return result != null && !result.contains("error")
    }

    /**
     * 停止播放
     */
    suspend fun stopPlayback(): Boolean {
        val result = call("stop")
        return result != null
    }

    /**
     * 设置音量 (0-100)
     */
    suspend fun setVolume(volume: Int): Boolean {
        val result = call("set_volume", listOf(volume.coerceIn(0, 100)))
        return result != null
    }

    /**
     * 获取音量
     */
    suspend fun getVolume(): Int {
        val result = call("get_volume")
        return result?.toIntOrNull() ?: 0
    }

    /**
     * 获取设备信息
     */
    suspend fun getDeviceInfo(): Map<String, Any?> {
        val result = call("get_prop", listOf("power", "volume", "mute"))
        return try {
            val json = JSONObject(result ?: "{}")
            json.keys().asSequence().associateWith { json.opt(it) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // ============ 内部方法 ============

    private fun createHelloPacket(): ByteArray {
        val packet = ByteArray(16)
        // Magic
        packet[0] = (MAGIC shr 8).toByte()
        packet[1] = (MAGIC and 0xFF).toByte()
        // Length (high byte)
        packet[2] = 0x00
        packet[3] = 0x00
        // Reserved
        packet[4] = 0xFF.toByte()
        packet[5] = 0xFF.toByte()
        // Device ID (0 for hello)
        packet[6] = 0x00
        packet[7] = 0x00
        packet[8] = 0x00
        packet[9] = 0x00
        // Timestamp
        val now = (System.currentTimeMillis() / 1000).toInt()
        packet[10] = ((now shr 24) and 0xFF).toByte()
        packet[11] = ((now shr 16) and 0xFF).toByte()
        packet[12] = ((now shr 8) and 0xFF).toByte()
        packet[13] = (now and 0xFF).toByte()
        // Checksum (0 for hello)
        packet[14] = 0x00
        packet[15] = 0x00
        return packet
    }

    private suspend fun sendRequest(method: String, params: List<Any?>): ByteArray {
        val address = InetAddress.getByName(device.ipAddress)

        // 构造JSON请求
        val requestJson = JSONObject().apply {
            put("id", System.currentTimeMillis())
            put("method", method)
            put("params", JSONArray(params))
        }

        val encrypted = encrypt(requestJson.toString().toByteArray(Charsets.UTF_8))

        // 构造完整数据包
        val packet = ByteArray(16 + encrypted.size)
        // Magic
        packet[0] = (MAGIC shr 8).toByte()
        packet[1] = (MAGIC and 0xFF).toByte()
        // Length
        val totalLength = packet.size
        packet[2] = ((totalLength shr 8) and 0xFF).toByte()
        packet[3] = (totalLength and 0xFF).toByte()
        // Reserved
        packet[4] = 0x00
        packet[5] = 0x00
        // Device ID
        packet[6] = ((deviceId shr 24) and 0xFF).toByte()
        packet[7] = ((deviceId shr 16) and 0xFF).toByte()
        packet[8] = ((deviceId shr 8) and 0xFF).toByte()
        packet[9] = (deviceId and 0xFF).toByte()
        // Timestamp
        val timestamp = (System.currentTimeMillis() / 1000).toInt()
        packet[10] = ((timestamp shr 24) and 0xFF).toByte()
        packet[11] = ((timestamp shr 16) and 0xFF).toByte()
        packet[12] = ((timestamp shr 8) and 0xFF).toByte()
        packet[13] = (timestamp and 0xFF).toByte()
        // Checksum placeholder (will be set after copy)
        packet[14] = 0x00
        packet[15] = 0x00

        // Copy encrypted data
        System.arraycopy(encrypted, 0, packet, 16, encrypted.size)

        // Calculate checksum
        val checksum = calculateChecksum(packet.copyOf(16))
        packet[14] = checksum[0]
        packet[15] = checksum[1]

        val sendPacket = DatagramPacket(packet, packet.size, address, device.port)
        socket?.send(sendPacket)

        // Receive response
        val buffer = ByteArray(2048)
        val receivePacket = DatagramPacket(buffer, buffer.size)
        socket?.receive(receivePacket)

        return buffer.copyOf(receivePacket.length)
    }

    private fun parseResponse(response: ByteArray): String? {
        if (response.size < 16) return null

        // Parse header
        val length = ((response[2].toInt() and 0xFF) shl 8) or (response[3].toInt() and 0xFF)

        // Decrypt payload
        val payload = response.copyOfRange(16, response.size)
        val decrypted = decrypt(payload)

        return try {
            String(decrypted, Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed", e)
            null
        }
    }

    private fun encrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(key, ALGORITHM)
        val ivSpec = IvParameterSpec(iv)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
        return cipher.doFinal(data)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(key, ALGORITHM)
        val ivSpec = IvParameterSpec(iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
        return cipher.doFinal(data)
    }

    private fun calculateChecksum(header: ByteArray): ByteArray {
        val digest = java.security.MessageDigest.getInstance("MD5")
        digest.update(header)
        digest.update(token)
        return digest.digest().copyOfRange(14, 16)
    }

    private fun hexStringToByteArray(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(hex[i], 16) shl 4) + Character.digit(hex[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }
}
