package com.radio.xiaomiapp.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * 局域网设备发现管理器
 * version: 0.0.1
 * 
 * 使用Android NsdManager进行mDNS服务发现，
 * 主要搜索Xiaomi设备的miio服务 (_miio._udp)
 */
class DeviceDiscoveryManager(private val context: Context) {

    private val nsdManager: NsdManager =
        context.getSystemService(Context.NSD_SERVICE) as NsdManager

    companion object {
        private const val TAG = "DeviceDiscovery"
        // Xiaomi MiIO mDNS服务类型
        private const val MIIO_SERVICE_TYPE = "_miio._udp."
        // 小爱音箱的设备型号前缀
        private val XIAOMI_SPEAKER_MODELS = listOf(
            "xplay",        // 小爱音箱 Play
            "xiaomiio",     // 通用米家设备
            "lumi",         // Lumi品牌
            "roborock",     // 石头
            "philips"       // 飞利浦部分设备
        )
    }

    /**
     * 发现局域网中的小爱音箱
     * 返回一个Flow，每发现一个新设备就发射
     */
    fun discoverXiaomiSpeakers(): Flow<DiscoveredDevice> = callbackFlow {
        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                Log.d(TAG, "Discovery started for: $serviceType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "Service found: ${serviceInfo.serviceName} - ${serviceInfo.serviceType}")
                try {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            Log.e(TAG, "Resolve failed: $errorCode")
                        }

                        override fun onServiceResolved(resolvedServiceInfo: NsdServiceInfo) {
                            val device = parseServiceInfo(resolvedServiceInfo)
                            if (device != null) {
                                Log.i(TAG, "Discovered Xiaomi device: ${device.name} at ${device.ipAddress}")
                                trySend(device)
                            }
                        }
                    })
                } catch (e: Exception) {
                    Log.e(TAG, "Error resolving service", e)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "Service lost: ${serviceInfo.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(TAG, "Discovery stopped for: $serviceType")
                close()
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "Discovery start failed: $errorCode")
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "Discovery stop failed: $errorCode")
            }
        }

        try {
            nsdManager.discoverServices(MIIO_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start discovery", e)
            close(e)
        }

        awaitClose {
            try {
                nsdManager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
                // Already stopped
            }
        }
    }

    /**
     * 解析服务信息为设备对象
     */
    private fun parseServiceInfo(serviceInfo: NsdServiceInfo): DiscoveredDevice? {
        val serviceName = serviceInfo.serviceName
        val ip = serviceInfo.host.hostAddress ?: return null
        val port = serviceInfo.port

        // 获取TXT记录中的额外信息
        val txtRecords = serviceInfo.attributes
        val model = txtRecords?.get("model")?.toString(Charsets.UTF_8) ?: guessModel(serviceName)
        val token = txtRecords?.get("token")?.toString(Charsets.UTF_8) ?: ""
        val mac = txtRecords?.get("mac")?.toString(Charsets.UTF_8)

        // 检查是否是小米音箱（基于型号或服务名特征）
        val isXiaomiSpeaker = XIAOMI_SPEAKER_MODELS.any { 
            model?.contains(it, ignoreCase = true) == true ||
            serviceName.contains("xiaomi", ignoreCase = true) ||
            serviceName.contains("mijia", ignoreCase = true) ||
            serviceName.contains("miio", ignoreCase = true)
        }

        if (!isXiaomiSpeaker) return null

        return DiscoveredDevice(
            name = serviceName.removeSuffix(".$MIIO_SERVICE_TYPE"),
            model = model,
            ipAddress = ip,
            port = port,
            token = token,
            macAddress = mac
        )
    }

    private fun guessModel(serviceName: String): String? {
        return when {
            serviceName.contains("xplay", ignoreCase = true) -> "xiaomi-speaker-play"
            serviceName.contains("mini", ignoreCase = true) -> "xiaomi-speaker-mini"
            serviceName.contains("pro", ignoreCase = true) -> "xiaomi-speaker-pro"
            else -> null
        }
    }
}

/**
 * 已发现的设备数据类
 */
data class DiscoveredDevice(
    val name: String,
    val model: String?,
    val ipAddress: String,
    val port: Int = 54321,
    val token: String = "",
    val macAddress: String? = null
) {
    fun toSpeakerDevice(): SpeakerDevice {
        return SpeakerDevice(
            name = name,
            model = model,
            ipAddress = ipAddress,
            port = port,
            token = token,
            macAddress = macAddress,
            isOnline = true,
            discoveredBy = "discovered"
        )
    }
}
