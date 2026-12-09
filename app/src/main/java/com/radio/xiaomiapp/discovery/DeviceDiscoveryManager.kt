package com.radio.xiaomiapp.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.InetAddress

/**
 * 小米 IoT 设备发现管理器 —— 通过 NsdManager 发现 `_miio._udp` 类型服务。
 *
 * 发现流程：
 * 1. startDiscovery() 开始扫描
 * 2. onServiceFound 触发 resolveService 拿到 IP / port
 * 3. onServiceResolved 组装 DiscoveredDevice，发给 Flow
 *
 * 最终 Flow 完成后 NsdManager 停止扫描。
 */
class DeviceDiscoveryManager(private val context: Context) {

    private val nsdManager: NsdManager by lazy {
        context.getSystemService(Context.NSD_SERVICE) as NsdManager
    }

    /** 当前活跃的监听器集合，避免多订阅者冲突 */
    private val discoveryListeners = mutableSetOf<NsdManager.DiscoveryListener>()
    private val resolveListeners = mutableSetOf<NsdManager.ResolveListener>()

    /**
     * 发现 [serviceType] 类型的小米 IoT 设备。
     * 返回一个 Flow；收集者负责在不再需要时取消收集以停止扫描。
     */
    fun discover(serviceType: String = MIIO_SERVICE_TYPE): Flow<DiscoveredDevice> = callbackFlow {
        val discoveryListener = object : NsdManager.DiscoveryListener {

            override fun onDiscoveryStarted(regType: String) {
                Log.d(TAG, "Discovery started for $regType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "Service found: ${serviceInfo.serviceName}")
                if (serviceInfo.serviceType == serviceType) {
                    val resolveListener = object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                            Log.w(TAG, "Resolve failed: $errorCode for ${serviceInfo?.serviceName}")
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            try {
                                val address: InetAddress = serviceInfo.host
                                val device = DiscoveredDevice(
                                    name = serviceInfo.serviceName,
                                    ipAddress = address.hostAddress ?: return,
                                    port = serviceInfo.port,
                                    host = address,
                                    serviceInfo = serviceInfo
                                )
                                trySend(device)
                            } catch (e: Exception) {
                                Log.e(TAG, "Resolve error", e)
                            }
                        }
                    }
                    resolveListeners += resolveListener
                    try {
                        nsdManager.resolveService(serviceInfo, resolveListener)
                    } catch (_: IllegalStateException) { /* 重复 resolve 忽略 */ }
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "Service lost: ${serviceInfo.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(TAG, "Discovery stopped for $serviceType")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "Start failed $serviceType error=$errorCode")
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "Stop failed $serviceType error=$errorCode")
            }
        }

        discoveryListeners += discoveryListener
        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e(TAG, "discoverServices exception", e)
            close(e)
        }

        awaitClose {
            // 停止所有已注册的监听器
            discoveryListeners.toList().forEach { listener ->
                try { nsdManager.stopServiceDiscovery(listener) } catch (_: Exception) {}
            }
            discoveryListeners.clear()
            resolveListeners.clear()
        }
    }

    /** 立即停止所有发现。 */
    fun stopAll() {
        discoveryListeners.toList().forEach {
            try { nsdManager.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        discoveryListeners.clear()
        resolveListeners.clear()
    }

    companion object {
        private const val TAG = "DeviceDiscovery"
        const val MIIO_SERVICE_TYPE = "_miio._udp."
    }
}

/**
 * 发现到的原始设备数据。还没有 token，需要后续 MiIO hello 握手拿到。
 */
data class DiscoveredDevice(
    val name: String,
    val ipAddress: String,
    val port: Int,
    val host: InetAddress,
    val serviceInfo: NsdServiceInfo
) {
    /** 转为 SpeakerDevice 占位实体（token 为空，待握手填充） */
    fun toSpeakerDevice(token: String = "", model: String? = null): SpeakerDevice =
        SpeakerDevice(
            name = name.ifBlank { "未知音箱" },
            ipAddress = ipAddress,
            port = port,
            token = token,
            model = model,
            discoveredBy = SpeakerDevice.DISCOVERED_AUTO
        )
}
