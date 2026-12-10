package com.radio.xiaomiapp.sources

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Radio Browser 数据解析单元测试
 * 版本：0.1.0
 */
class RadioBrowserApiTest {

    private val json = """
        [
          {
            "name": "CNR-1 中国之声",
            "url": "https://lhttp.qtfm.cn/live/15318317/64k.mp3",
            "url_resolved": "https://lhttp.qtfm.cn/live/15318317/64k.mp3",
            "homepage": "http://www.cnr.cn/",
            "favicon": "http://www.cnr.cn/favicon.ico",
            "country": "China",
            "language": "chinese",
            "tags": "news,talk",
            "codec": "MP3",
            "bitrate": 64,
            "hls": 0
          },
          {
            "name": "CCTV-13",
            "url": "https://example.com/cctv13.m3u8",
            "url_resolved": "https://example.com/cctv13.m3u8",
            "tags": "news",
            "codec": "AAC",
            "hls": 1
          },
          {
            "name": "无地址电台",
            "url": ""
          }
        ]
    """.trimIndent()

    @Test
    fun parseStations_mapsFieldsAndSkipsEmpty() {
        val list = RadioBrowserApi().parseStations(JSONArray(json), "radio_browser")
        assertEquals(2, list.size)
        val first = list[0]
        assertEquals("CNR-1 中国之声", first.name)
        assertEquals("China", first.country)
        assertEquals("chinese", first.language)
        assertEquals("news", first.genre)
        assertEquals("MP3", first.codec)
        assertEquals(64, first.bitrate)
        assertTrue(!first.streamUrl.isBlank())
    }

    @Test
    fun parseStations_detectsHls() {
        val list = RadioBrowserApi().parseStations(JSONArray(json), "radio_browser")
        assertEquals("HLS", list[1].streamFormat)
    }
}
