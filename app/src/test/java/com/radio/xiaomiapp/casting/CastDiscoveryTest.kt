package com.radio.xiaomiapp.casting

import com.radio.xiaomiapp.discovery.SpeakerDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一投放映射与路由单元测试
 * 版本：0.1.7
 */
class CastDiscoveryTest {

    private fun speaker(
        ip: String,
        name: String,
        channels: Set<SpeakerDiscovery.Channel>,
        avTransport: String? = null
    ) = SpeakerDiscovery.DiscoveredSpeaker(
        ip = ip,
        name = name,
        avTransportUrl = avTransport,
        channels = channels
    )

    @Test
    fun mapsDlnaAsPlayable() {
        val list = CastDiscovery.fromDiscovered(
            listOf(
                speaker(
                    "192.168.1.10",
                    "小爱音箱",
                    setOf(SpeakerDiscovery.Channel.SSDP),
                    "http://192.168.1.10:49152/AVTransport"
                )
            )
        )
        val device = list.first { it.host == "192.168.1.10" }
        assertEquals(CastProtocol.DLNA, device.protocol)
        assertTrue(device.canPlay)
        assertEquals(CastRoute.Dlna("http://192.168.1.10:49152/AVTransport", null), CastRouter.route(device))
    }

    @Test
    fun airPlayOnlyIsNotPlayableWithReason() {
        val list = CastDiscovery.fromDiscovered(
            listOf(
                speaker(
                    "192.168.1.11",
                    "AirPlay 音箱",
                    setOf(SpeakerDiscovery.Channel.AIRPLAY)
                )
            )
        )
        val device = list.first { it.host == "192.168.1.11" }
        assertEquals(CastProtocol.AIRPLAY, device.protocol)
        assertFalse(device.canPlay)
        val route = CastRouter.route(device)
        assertTrue(route is CastRoute.Unsupported)
        assertTrue((route as CastRoute.Unsupported).reason.contains("AirPlay"))
    }

    @Test
    fun miioOnlyGuidesToSystemMiPlayOrBluetooth() {
        val list = CastDiscovery.fromDiscovered(
            listOf(
                speaker(
                    "192.168.1.12",
                    "小米音箱",
                    setOf(SpeakerDiscovery.Channel.MIIO)
                )
            )
        )
        val device = list.first { it.host == "192.168.1.12" }
        assertEquals(CastProtocol.MIIO, device.protocol)
        assertFalse(device.canPlay)
        val route = CastRouter.route(device)
        assertTrue(route is CastRoute.Unsupported)
        assertTrue((route as CastRoute.Unsupported).reason.contains("系统小米妙播"))
    }

    @Test
    fun miplayChannelIsPlayableDirect() {
        val list = CastDiscovery.fromDiscovered(
            listOf(
                speaker(
                    "192.168.1.13",
                    "小米音箱",
                    setOf(SpeakerDiscovery.Channel.MIPLAY)
                )
            )
        )
        val device = list.first { it.host == "192.168.1.13" }
        assertEquals(CastProtocol.MIPLAY, device.protocol)
        assertTrue(device.canPlay)
        assertEquals(CastRoute.MiPlay("192.168.1.13"), CastRouter.route(device))
    }

    @Test
    fun alwaysAddsSystemMiPlayAndBluetoothEntries() {
        val list = CastDiscovery.fromDiscovered(emptyList())
        assertEquals(2, list.size)
        assertEquals(CastRoute.SystemMiPlay, CastRouter.route(list[0]))
        assertEquals(CastRoute.Bluetooth, CastRouter.route(list[1]))
    }

    @Test
    fun dlnaWithoutControlUrlIsUnsupported() {
        val device = CastDevice(
            id = "dlna:1",
            name = "坏设备",
            protocol = CastProtocol.DLNA,
            controlUrl = null
        )
        assertTrue(CastRouter.route(device) is CastRoute.Unsupported)
    }
}
