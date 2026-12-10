package com.radio.xiaomiapp.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放列表解析单元测试
 * 版本：0.1.0
 */
class PlaylistParserTest {

    @Test
    fun parseM3u_extractsNameAndUrl() {
        val content = """
            #EXTM3U
            #EXTINF:-1,中国之声
            http://example.com/cnr1.mp3
            #EXTINF:-1,音乐台
            https://example.com/music.aac
        """.trimIndent()
        val entries = PlaylistParser.parse(content, "http://example.com/list.m3u")
        assertEquals(2, entries.size)
        assertEquals("中国之声", entries[0].name)
        assertEquals("http://example.com/cnr1.mp3", entries[0].url)
    }

    @Test
    fun parseM3u_resolvesRelativeUrl() {
        val content = "#EXTM3U\n#EXTINF:-1,相对台\n/stream/1.mp3"
        val entries = PlaylistParser.parse(content, "http://example.com/list.m3u")
        assertEquals("http://example.com/stream/1.mp3", entries[0].url)
    }

    @Test
    fun parsePls_extractsFileTitle() {
        val content = """
            [playlist]
            File1=http://example.com/a.mp3
            Title1=电台A
            NumberOfEntries=1
        """.trimIndent()
        val entries = PlaylistParser.parse(content, "http://example.com/a.pls")
        assertEquals(1, entries.size)
        assertEquals("电台A", entries[0].name)
        assertEquals("http://example.com/a.mp3", entries[0].url)
    }

    @Test
    fun parsePlain_returnsUrls() {
        val entries = PlaylistParser.parse(
            "http://a.com/1.mp3\n#comment\nhttp://a.com/2.mp3",
            ""
        )
        assertEquals(2, entries.size)
    }

    @Test
    fun isPlaylistUrl_m3uAndPlsOnly() {
        assertTrue(PlaylistParser.isPlaylistUrl("http://a.com/x.m3u"))
        assertTrue(PlaylistParser.isPlaylistUrl("http://a.com/x.pls?x=1"))
        assertTrue(!PlaylistParser.isPlaylistUrl("http://a.com/x.m3u8"))
        assertTrue(!PlaylistParser.isPlaylistUrl("http://a.com/x.mp3"))
    }
}
