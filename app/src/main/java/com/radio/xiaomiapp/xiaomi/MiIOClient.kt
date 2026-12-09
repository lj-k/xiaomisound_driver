package com.radio.xiaomiapp.xiaomi

import android.util.Log
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * MiIO UDP 协议客户端 —— 自研最小实现。
 *
 * 协议要点：
 * - 端口 54321，UDP
 * - Hello 包：16 字节固定头部，magic=0x2131, length=32, type=1
 *   发送后收到 32 字节响应，后 16 字节为 device token
 * - 正式请求：JSON payload + AES-CBC 加密（key=MD5(token), iv=key[0..15]）
 *   密文前加 16 字节随机数 + 4 字节 magic + 4 字节 length + 4 字节 0 + 4 字节 deviceId(network byte order)
 *
 * 所有对外方法都是 suspend，内部切换到 IO dispatcher 执行 UDP。
 */
class MiIOClient(private val device: SpeakerDevice) {

    private var socket: DatagramSocket? = null
    private var token: ByteArray? = null
    private var key: ByteArray? = null
    private var iv: ByteArray? = null
    private var deviceId: Int = 0
    private var serverStamp: Long = 0L
    private var connected = false

    /** 是否已经通过 hello 握手。 */
    val isConnected: Boolean get() = connected

    /** 上一次 hello/调用获得的 deviceId（网络序）。 */
    fun getDeviceId(): Int = deviceId

    /**
     * 建立连接：hello 握手，拿到 token / deviceId。
     * 若构造时 device.token 已存在则跳过 hello，直接进入 call 态。
     */
    suspend fun connect(): SpeakerDevice = withContext(Dispatchers.IO) {
        if (connected) return@withContext device

        val sock = DatagramSocket(null)
        sock.reuseAddress = true
        // 绑定一个临时本地端口；目标为 device ip:port
        sock.bind(null)
        socket = sock

        try {
            if (device.token.isBlank()) {
                val helloResp = sendHello()
                token = helloResp.copyOfRange(16, 32)
                deviceId = bytesToInt(helloResp.copyOfRange(8, 12))
            } else {
                token = hexToBytes(device.token)
            }
            key = md5(token!!)
            iv = key!!.copyOfRange(0, 16)
            connected = true
            device.copy(
                token = token!!.joinToString("") { "%02x".format(it) },
                isOnline = true
            )
        } catch (e: Exception) {
            Log.e(TAG, "connect failed", e)
            disconnect()
            throw e
        }
    }

    /** 关闭 UDP socket。 */
    fun disconnect() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        token = null
        key = null
        iv = null
        deviceId = 0
        serverStamp = 0
        connected = false
    }

    // ========================== 高层便捷 API ==========================

    /** 播放指定 URL 的音频。 */
    suspend fun playUrl(url: String, type: Int = 1): JSONObject? = call(
        "player_play_url",
        listOf(url, type)
    )

    /** 停止播放。 */
    suspend fun stopPlayback(): JSONObject? = call("player_stop", emptyList<Any>())

    /** 设置音量 0..100。 */
    suspend fun setVolume(volume: Int): JSONObject? = call("volume_set", listOf(volume.coerceIn(0, 100)))

    /** 查询当前音量。 */
    suspend fun getVolume(): Int? = runCatching {
        val resp = call("volume_get", emptyList<Any>())
        resp?.optInt("result")
    }.getOrNull()

    /** 获取设备信息（型号、固件等）。 */
    suspend fun getDeviceInfo(): JSONObject? = call(
        "get_prop",
        listOf(arrayOf("use_time", "deviceName", "model"))
    )

    /** 查询是否在播放（针对 play_url 类设备有限支持）。 */
    suspend fun isPlaying(): Int? = runCatching {
        call("player_get_play_type", emptyList<Any>())?.optInt("result")
    }.getOrNull()

    // ========================== 底层 call ==========================

    /**
     * 调用任意 MiIO 方法。
     * 先确保 [connect] 已执行，否则抛 IllegalStateException。
     */
    suspend fun call(method: String, params: Any): JSONObject? = withContext(Dispatchers.IO) {
        if (!connected) throw IllegalStateException("MiIO not connected, call connect() first")
        val sock = socket ?: throw IllegalStateException("Socket closed")
        val keyB = key ?: throw IllegalStateException("No session key")
        val ivB = iv ?: throw IllegalStateException("No session iv")

        val id = UUID.randomUUID().mostSignificantBits and 0xFFFFFFFFL
        val envelope = JSONObject().apply {
            put("id", id)
            put("method", method)
            put("params", JSONObject.wrap(params) ?: params)
        }

        val jsonBytes = envelope.toString().toByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyB, "AES"), IvParameterSpec(ivB))
        val encrypted = cipher.doFinal(jsonBytes)

        val random = ByteArray(16).also {
            for (i in it.indices) it[i] = (Math.random() * 256).toInt().toByte()
        }

        val length = encrypted.size + 32 // payload + random(16) + 16byte overhead
        val magic = byteArrayOf(0x21, 0x31)
        val type = byteArrayOf(0x00, 0x00)
        val devId = intToBytes(deviceId)
        val stampBytes = intToBytes((serverStamp + 1).toInt())
        serverStamp += 1

        val header = random + magic + intToBytes(length) + type + devId + stampBytes + token!!
        val packetBytes = header + encrypted

        sendAndReceive(sock, packetBytes, 4096)?.let { responseRaw ->
            parseResponse(responseRaw, keyB, ivB)
        }
    }

    // ========================== UDP I/O ==========================

    private suspend fun sendHello(): ByteArray {
        val sock = socket ?: throw IllegalStateException("socket null")
        // 固定 32 字节 hello
        val hello = byteArrayOf(
            0x21.toByte(), 0x31.toByte(),                     // magic
            0x00.toByte(), 0x20.toByte(),                     // length=32
            0x00.toByte(), 0x00.toByte(),                     // type
            0xff.toByte(), 0xff.toByte(),                      // unassigned
            0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), // deviceId
            0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), // stamp
            0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),        // 4 字节 0
        ) + ByteArray(8) { 0 }            // 补齐到 32

        return sendAndReceive(sock, hello, 4096)
            ?: throw IllegalStateException("hello no response")
    }

    private fun sendAndReceive(sock: DatagramSocket, payload: ByteArray, bufferSize: Int): ByteArray? {
        val target = InetSocketAddress(device.ipAddress, device.port)
        val sendPacket = DatagramPacket(payload, payload.size, target)
        sock.soTimeout = SOCKET_TIMEOUT_MS
        sock.send(sendPacket)

        val buf = ByteArray(bufferSize)
        val recv = DatagramPacket(buf, buf.size)
        sock.receive(recv)
        return buf.copyOfRange(0, recv.length)
    }

    private fun parseResponse(raw: ByteArray, keyB: ByteArray, ivB: ByteArray): JSONObject? {
        if (raw.size < 40) return null
        val length = bytesToInt(raw.copyOfRange(16, 20))
        if (raw.size < 16 + 32 + length - 32) return null // 长度校验宽松
        val encryptedStart = 16 + 32 // random(16)+overhead(16)
        val ciphered = raw.copyOfRange(encryptedStart, raw.size)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyB, "AES"), IvParameterSpec(ivB))
        val plain = cipher.doFinal(ciphered)
        return runCatching { JSONObject(String(plain)) }.getOrNull()
    }

    // ========================== 工具函数 ==========================

    companion object {
        private const val TAG = "MiIOClient"
        private const val SOCKET_TIMEOUT_MS = 3000

        private fun md5(input: ByteArray): ByteArray {
            val md = MessageDigest.getInstance("MD5")
            return md.digest(input)
        }

        private fun hexToBytes(hex: String): ByteArray {
            require(hex.length % 2 == 0)
            return ByteArray(hex.length / 2) {
                hex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
            }
        }

        private fun intToBytes(value: Int): ByteArray {
            val b = ByteArray(4)
            b[0] = (value ushr 24).toByte()
            b[1] = (value ushr 16).toByte()
            b[2] = (value ushr 8).toByte()
            b[3] = value.toByte()
            return b
        }

        private fun bytesToInt(b: ByteArray): Int {
            require(b.size >= 4)
            return ((b[0].toInt() and 0xff) shl 24) or
                    ((b[1].toInt() and 0xff) shl 16) or
                    ((b[2].toInt() and 0xff) shl 8) or
                    (b[3].toInt() and 0xff)
        }
    }
}
