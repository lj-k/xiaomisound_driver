package com.radio.xiaomiapp.sources.providers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新增静态音频源的基本校验（不访问网络）。
 * 版本：0.01
 */
class NewProvidersTest {

    @Test
    fun radioParadise_hasSixVerifiedChannels() = runBlocking {
        val result = RadioParadiseProvider().fetch()
        assertTrue(result.success)
        assertEquals(6, result.stations.size)
        assertTrue(result.stations.all { it.streamUrl.startsWith("https://stream.radioparadise.com/") })
    }

    @Test
    fun onlyHit_hasFiveChannels() = runBlocking {
        val result = OnlyHitProvider().fetch()
        assertTrue(result.success)
        assertEquals(5, result.stations.size)
        assertTrue(result.stations.all { it.streamUrl.startsWith("https://cdn.onlyhitsradio.net/") })
    }

    @Test
    fun swissRadio_hasThreeChannels() = runBlocking {
        val result = SwissRadioProvider().fetch()
        assertTrue(result.success)
        assertEquals(3, result.stations.size)
        assertTrue(result.stations.all { it.streamUrl.startsWith("https://stream.srg-ssr.ch/") })
    }
}
