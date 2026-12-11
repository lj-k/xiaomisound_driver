package com.radio.xiaomiapp.casting

import com.radio.xiaomiapp.discovery.SpeakerDiscovery

/**
 * 统一发现映射：把现有 SSDP/mDNS 扫描结果转换为带协议标识的 CastDevice。
 * 不改变扫描行为，只统一“设备是什么协议、能不能投”的表达。
 * 版本：0.1.7
 */
object CastDiscovery {

    const val SYSTEM_MIPLAY_ID = "virtual:system-miplay"
    const val BLUETOOTH_ID = "virtual:bluetooth"

    private const val AIRPLAY_UNSUPPORTED =
        "该设备仅提供 AirPlay，当前版本暂未实现 AirPlay 发送，可先用系统投放或蓝牙"
    private const val MIIO_UNSUPPORTED =
        "仅发现小米妙播/MiIO 服务，未提供 DLNA 控制地址；请使用系统小米妙播或蓝牙"

    fun fromDiscovered(devices: List<SpeakerDiscovery.DiscoveredSpeaker>): List<CastDevice> {
        val mapped = devices.map { device ->
            when {
                device.canCast -> CastDevice(
                    id = "dlna:${device.ip}",
                    name = device.name,
                    protocol = CastProtocol.DLNA,
                    host = device.ip,
                    controlUrl = device.avTransportUrl,
                    renderingControlUrl = device.renderingControlUrl,
                    canPlay = true
                )

                device.channels.contains(SpeakerDiscovery.Channel.MIPLAY) -> CastDevice(
                    id = "miplay:${device.ip}",
                    name = device.name,
                    protocol = CastProtocol.MIPLAY,
                    host = device.ip,
                    canPlay = true
                )

                device.channels.contains(SpeakerDiscovery.Channel.AIRPLAY) -> CastDevice(
                    id = "airplay:${device.ip}",
                    name = device.name,
                    protocol = CastProtocol.AIRPLAY,
                    host = device.ip,
                    canPlay = false,
                    reason = AIRPLAY_UNSUPPORTED
                )

                device.channels.contains(SpeakerDiscovery.Channel.MIIO) ||
                    device.channels.contains(SpeakerDiscovery.Channel.MDNS) -> CastDevice(
                    id = "miio:${device.ip}",
                    name = device.name,
                    protocol = CastProtocol.MIIO,
                    host = device.ip,
                    canPlay = false,
                    reason = MIIO_UNSUPPORTED
                )

                else -> CastDevice(
                    id = "unknown:${device.ip}",
                    name = device.name,
                    protocol = CastProtocol.MIIO,
                    host = device.ip,
                    canPlay = false,
                    reason = MIIO_UNSUPPORTED
                )
            }
        }
        return mapped + virtualDevices()
    }

    fun virtualDevices(): List<CastDevice> = listOf(
        CastDevice(
            id = SYSTEM_MIPLAY_ID,
            name = "系统小米妙播",
            protocol = CastProtocol.SYSTEM_MIPLAY,
            canPlay = true,
            isVirtual = true
        ),
        CastDevice(
            id = BLUETOOTH_ID,
            name = "蓝牙输出",
            protocol = CastProtocol.BLUETOOTH,
            canPlay = true,
            isVirtual = true
        )
    )
}
