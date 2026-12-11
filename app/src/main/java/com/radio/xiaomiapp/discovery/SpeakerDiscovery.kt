package com.radio.xiaomiapp.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 小爱音箱局域网发现：SSDP + mDNS（MiIO/MIoT/AirPlay）+ MiIO UDP 54321 三通道
 * 版本：0.1.7
 */
class SpeakerDiscovery(private val context: Context) {

    companion object {
        private const val TAG = "SpeakerDiscovery"
        private const val MIIO_PORT = 54321
        private const val MDNS_MIIO = "_miio._udp."
        private const val MDNS_MIOT = "_miot._udp."
        private const val MDNS_AIRPLAY = "_airplay._tcp."
        private const val MDNS_RAOP = "_raop._tcp."
    }

    enum class Channel { SSDP, MDNS, MIIO, AIRPLAY, MIPLAY }

    data class DiscoveredSpeaker(
        val ip: String,
        val name: String,
        val model: String? = null,
        val manufacturer: String? = null,
        val udn: String? = null,
        val location: String? = null,
        val avTransportUrl: String? = null,
        val renderingControlUrl: String? = null,
        val channels: Set<Channel> = emptySet(),
        val isLikelyXiaomi: Boolean = false
    ) {
        val canCast: Boolean get() = !avTransportUrl.isNullOrBlank()
        val channelText: String get() = channels.joinToString("+") { it.name }
    }

    data class Report(
        val devices: List<DiscoveredSpeaker>,
        val errors: Map<Channel, String>,
        val wifiConnected: Boolean,
        val cancelled: Boolean = false
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    @Volatile
    private var cancelled = false

    /** 执行一次扫描，onUpdate 在发现新设备时回调（主线程） */
    suspend fun scan(
        timeoutMs: Long = 5000,
        onUpdate: (List<DiscoveredSpeaker>) -> Unit
    ): Report = withContext(Dispatchers.IO) {
        cancelled = false
        val wifiConnected = NetworkUtils.isWifiConnected(context)
        if (!wifiConnected) {
            AppLog.w(TAG, "未连接WiFi，无法扫描局域网")
            return@withContext Report(emptyList(), emptyMap(), false)
        }
        val localIp = NetworkUtils.localIpv4()
        AppLog.i(TAG, "开始扫描局域网，本机IP=$localIp")
        if (localIp == null) {
            return@withContext Report(
                emptyList(),
                mapOf(Channel.SSDP to "无法获取本机局域网IP"),
                true
            )
        }

        val wifiManager = NetworkUtils.wifiManager(context)
        val multicastLock = wifiManager?.createMulticastLock("XiaomiRadioDiscovery")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        @Suppress("DEPRECATION")
        val wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "XiaomiRadioDiscovery")
            ?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }

        val devices = ConcurrentHashMap<String, MutableDevice>()
        val errors = ConcurrentHashMap<Channel, String>()

        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        fun publish() {
            val list = devices.values.map { it.toImmutable() }.sortedWith(
                compareByDescending<DiscoveredSpeaker> { it.isLikelyXiaomi }
                    .thenByDescending { it.canCast }
                    .thenBy { it.name }
            )
            mainHandler.post { runCatching { onUpdate(list) } }
        }

        try {
            coroutineScope {
                val ssdpJob = async {
                    runCatching {
                        val responses = SsdpDiscovery().discover(timeoutMs = timeoutMs)
                        if (responses.isEmpty()) {
                            errors[Channel.SSDP] = "未收到 SSDP 响应（可能路由器开启AP隔离或设备未开启DLNA）"
                        }
                        responses.map { response ->
                            async {
                                mergeSsdp(devices, response)
                                publish()
                            }
                        }.awaitAll()
                    }.onFailure {
                        errors[Channel.SSDP] = it.message ?: "SSDP 扫描失败"
                        AppLog.e(TAG, "SSDP 扫描失败", it)
                    }
                }

                val mdnsJob = async {
                    // iOS 通过 Bonjour/AirPlay 找音箱；小米妙播设备通常也会广播 MiIO/MIoT
                    listOf(
                        MDNS_MIIO to 1200L,
                        MDNS_MIOT to 900L,
                        MDNS_AIRPLAY to 1200L,
                        MDNS_RAOP to 900L
                    ).forEach { (type, duration) ->
                        runCatching {
                            discoverMdns(devices, type, duration) { publish() }
                        }.onFailure {
                            AppLog.w(TAG, "mDNS $type 扫描失败: ${it.message}")
                        }
                    }
                }

                val miioJob = async {
                    runCatching {
                        probeMiio(devices, localIp) { publish() }
                    }.onFailure {
                        errors[Channel.MIIO] = it.message ?: "端口探测失败"
                        AppLog.w(TAG, "MiIO 探测失败", it)
                    }
                }

                val miplayJob = async {
                    runCatching {
                        com.suitius.dlnacast.network.MiPlayMdnsDiscovery(context)
                            .discover(3000)
                            .forEach { renderer ->
                                devices.compute(renderer.host) { _, existing ->
                                    val device = existing ?: MutableDevice(renderer.host)
                                    if (device.name.isNullOrBlank()) device.name = renderer.name
                                    device.channels += Channel.MIPLAY
                                    device.isXiaomi = true
                                    device
                                }
                                publish()
                            }
                    }.onFailure {
                        AppLog.w(TAG, "MiPlay mDNS 扫描失败: ${it.message}")
                    }
                }

                listOf(ssdpJob, mdnsJob, miioJob, miplayJob).awaitAll()
            }
            publish()
            Report(devices.values.map { it.toImmutable() }, errors, true, cancelled)
        } finally {
            runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
            runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
            AppLog.i(TAG, "扫描结束，共 ${devices.size} 台设备，取消=$cancelled")
        }
    }

    fun cancel() {
        cancelled = true
    }

    private suspend fun mergeSsdp(
        devices: ConcurrentHashMap<String, MutableDevice>,
        response: SsdpDiscovery.SsdpResponse
    ) {
        val xml = fetchDescription(response.location) ?: return
        val info = UpnpDescriptionParser.parse(xml, URL(response.location)) ?: return
        val host = runCatching { URL(response.location).host }.getOrNull() ?: return
        val avTransport = info.avTransport()
        val rendering = info.renderingControl()

        devices.compute(host) { _, existing ->
            val device = existing ?: MutableDevice(host)
            device.name = info.friendlyName ?: device.name ?: "UPnP 设备"
            device.model = info.modelName ?: device.model
            device.manufacturer = info.manufacturer ?: device.manufacturer
            device.udn = info.udn ?: device.udn
            device.location = response.location
            device.avTransportUrl = avTransport?.controlUrl
            device.renderingControlUrl = rendering?.controlUrl
            device.channels += Channel.SSDP
            device.isXiaomi = device.isXiaomi || info.isLikelyXiaomi()
            device
        }
    }

    private suspend fun fetchDescription(location: String): String? = runCatching {
        val request = Request.Builder().url(location).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            response.body?.string()
        }
    }.onFailure {
        AppLog.w(TAG, "获取设备描述失败: $location", it)
    }.getOrNull()

    private suspend fun discoverMdns(
        devices: ConcurrentHashMap<String, MutableDevice>,
        serviceType: String,
        durationMs: Long,
        onChange: () -> Unit
    ) {
        val resolved = ConcurrentHashMap<String, Boolean>()
        // 部分设备同一时间只允许一个 resolve，串行化避免 FAILURE_ALREADY_ACTIVE
        val pending = java.util.concurrent.ConcurrentLinkedQueue<NsdServiceInfo>()
        val resolving = java.util.concurrent.atomic.AtomicBoolean(false)

        fun resolveNext() {
            if (cancelled) {
                resolving.set(false)
                return
            }
            val next = pending.poll()
            if (next == null) {
                resolving.set(false)
                return
            }
            @Suppress("DEPRECATION")
            nsdManager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    AppLog.d(TAG, "mDNS 解析失败 ${info.serviceName}: $errorCode")
                    resolveNext()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val ip = info.host?.hostAddress
                    if (ip != null && resolved.putIfAbsent(ip, true) == null) {
                        val attrs = runCatching {
                            info.attributes.mapValues { (_, v) -> String(v, Charsets.UTF_8) }
                        }.getOrDefault(emptyMap())
                        fun attr(key: String): String? = attrs.entries
                            .firstOrNull { it.key.equals(key, true) }?.value
                        val friendly = attr("fn") ?: attr("name") ?: info.serviceName
                        val model = attr("model") ?: attr("md")
                        val isAirplay = serviceType.contains("airplay", true) ||
                            serviceType.contains("raop", true)
                        devices.compute(ip) { _, existing ->
                            val device = existing ?: MutableDevice(ip)
                            if (device.name.isNullOrBlank()) device.name = friendly
                            if (device.model.isNullOrBlank()) device.model = model
                            device.channels += if (isAirplay) Channel.AIRPLAY else Channel.MDNS
                            val haystack = listOfNotNull(friendly, model, info.serviceName).joinToString(" ")
                            device.isXiaomi = device.isXiaomi ||
                                haystack.contains("xiaomi", true) ||
                                haystack.contains("小爱") ||
                                haystack.contains("miio", true) ||
                                haystack.contains("mi sound", true)
                            device
                        }
                    }
                    onChange()
                    resolveNext()
                }
            })
        }

        fun enqueue(info: NsdServiceInfo) {
            pending.add(info)
            if (resolving.compareAndSet(false, true)) resolveNext()
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                AppLog.d(TAG, "mDNS 开始: $serviceType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                enqueue(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                AppLog.d(TAG, "mDNS 服务丢失: ${serviceInfo.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                AppLog.d(TAG, "mDNS 结束: $serviceType")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                AppLog.w(TAG, "mDNS 启动失败 $serviceType: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                AppLog.d(TAG, "mDNS 停止失败: $errorCode")
            }
        }

        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            delay(durationMs)
        } finally {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
    }

    private suspend fun probeMiio(
        devices: ConcurrentHashMap<String, MutableDevice>,
        localIp: String,
        onChange: () -> Unit
    ) {
        val socket = DatagramSocket().apply {
            broadcast = true
            soTimeout = 600
        }
        try {
            val hello = buildMiioHello()
            val targets = buildList {
                add("255.255.255.255")
                // 部分路由器丢弃全局广播，补充子网定向广播
                runCatching {
                    NetworkInterface.getByInetAddress(InetAddress.getByName(localIp))
                        ?.interfaceAddresses
                        ?.firstOrNull { it.broadcast != null }
                        ?.broadcast
                        ?.hostAddress
                }.getOrNull()?.let { add(it) }
                // 兜底：扫描同 /24 网段，提升 AP 隔离/广播过滤环境下的发现率
                val prefix = localIp.substringBeforeLast('.', "")
                if (prefix.isNotBlank()) {
                    val self = localIp.substringAfterLast('.').toIntOrNull()
                    (1..254).filter { it != self }.forEach { add("$prefix.$it") }
                }
            }.distinct()

            targets.forEach { target ->
                runCatching {
                    socket.send(
                        DatagramPacket(
                            hello, hello.size,
                            InetAddress.getByName(target), MIIO_PORT
                        )
                    )
                }
            }
            AppLog.d(TAG, "已发送 MiIO 握手，目标 ${targets.size} 个")

            val deadline = System.currentTimeMillis() + 2000
            val buffer = ByteArray(1024)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val ip = packet.address.hostAddress ?: continue
                    if (packet.length < 16) continue
                    val deviceId = ((buffer[8].toLong() and 0xFF) shl 24) or
                        ((buffer[9].toLong() and 0xFF) shl 16) or
                        ((buffer[10].toLong() and 0xFF) shl 8) or
                        (buffer[11].toLong() and 0xFF)
                    devices.compute(ip) { _, existing ->
                        val device = existing ?: MutableDevice(ip)
                        if (device.name.isNullOrBlank()) {
                            device.name = "小米设备 ${deviceId.toString().takeLast(4)}"
                        }
                        device.channels += Channel.MIIO
                        device.isXiaomi = true
                        device
                    }
                    AppLog.i(TAG, "MiIO 设备响应: $ip deviceId=$deviceId")
                    onChange()
                } catch (_: java.net.SocketTimeoutException) {
                    // 继续等待
                }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun buildMiioHello(): ByteArray {
        val header = ByteArray(16)
        header[0] = 0x21
        header[1] = 0x31
        header[2] = 0x00
        header[3] = 0x20
        header[4] = 0xFF.toByte()
        header[5] = 0xFF.toByte()
        header[6] = 0xFF.toByte()
        header[7] = 0xFF.toByte()
        val stamp = (System.currentTimeMillis() / 1000).toInt()
        header[12] = ((stamp shr 24) and 0xFF).toByte()
        header[13] = ((stamp shr 16) and 0xFF).toByte()
        header[14] = ((stamp shr 8) and 0xFF).toByte()
        header[15] = (stamp and 0xFF).toByte()
        val digest = MessageDigest.getInstance("MD5")
        digest.update(header)
        digest.update(ByteArray(16) { 0xFF.toByte() })
        return header + digest.digest()
    }

    private fun intToIp(value: Int): String {
        return "${value and 0xFF}.${(value shr 8) and 0xFF}.${(value shr 16) and 0xFF}.${(value shr 24) and 0xFF}"
    }

    private class MutableDevice(val ip: String) {
        var name: String? = null
        var model: String? = null
        var manufacturer: String? = null
        var udn: String? = null
        var location: String? = null
        var avTransportUrl: String? = null
        var renderingControlUrl: String? = null
        var isXiaomi: Boolean = false
        val channels = mutableSetOf<Channel>()

        fun toImmutable() = DiscoveredSpeaker(
            ip = ip,
            name = name ?: ip,
            model = model,
            manufacturer = manufacturer,
            udn = udn,
            location = location,
            avTransportUrl = avTransportUrl,
            renderingControlUrl = renderingControlUrl,
            channels = channels.toSet(),
            isLikelyXiaomi = isXiaomi
        )
    }
}
