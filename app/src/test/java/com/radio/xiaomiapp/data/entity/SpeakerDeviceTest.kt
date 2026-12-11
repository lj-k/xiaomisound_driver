package com.radio.xiaomiapp.data.entity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音箱投放能力判定：小米妙播直连设备没有 DLNA 地址，仍应可用于定时播放。
 * 版本：0.01
 */
class SpeakerDeviceTest {

    @Test
    fun miPlayOnlySpeaker_isEligibleForSchedule() {
        val miPlay = SpeakerDevice(
            name = "小爱音箱",
            ipAddress = "192.168.110.7",
            capabilities = "miio,miplay"
        )
        assertFalse(miPlay.canCast)
        assertTrue(miPlay.supportsMiPlay)
        assertTrue(miPlay.canCast || miPlay.supportsMiPlay)
    }

    @Test
    fun dlnaSpeaker_isEligibleForSchedule() {
        val dlna = SpeakerDevice(
            name = "旧音箱",
            ipAddress = "192.168.110.8",
            dlnaControlUrl = "http://192.168.110.8:49152/AVTransport/control"
        )
        assertTrue(dlna.canCast)
        assertTrue(dlna.canCast || dlna.supportsMiPlay)
    }
}
