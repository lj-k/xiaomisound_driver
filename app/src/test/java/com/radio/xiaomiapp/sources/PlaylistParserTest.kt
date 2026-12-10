package com.radio.xiaomiapp.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放列表解析单元测试
 * 版本：0.1.2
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

    // ===== corner case（0.1.2）=====

    @Test
    fun parseM3u_withBom_keepsName() {
        val content = "\uFEFF#EXTM3U\n#EXTINF:-1,台\nhttp://a/1.mp3"
        val entries = PlaylistParser.parse(content, "http://a/list.m3u")
        assertEquals(1, entries.size)
        assertEquals("台", entries[0].name)
    }

    @Test
    fun parseM3u_crlf_keepsName() {
        val content = "#EXTM3U\r\n#EXTINF:-1,台\r\nhttp://a/1.mp3\r\n"
        val entries = PlaylistParser.parse(content, "http://a/list.m3u")
        assertEquals(1, entries.size)
        assertEquals("台", entries[0].name)
        assertEquals("http://a/1.mp3", entries[0].url)
    }

    @Test
    fun parseM3u_relativePathWithoutSlash_resolved() {
        val content = "#EXTM3U\n#EXTINF:-1,X\nstream/1.mp3"
        val entries = PlaylistParser.parse(content, "http://h/dir/list.m3u")
        assertEquals(1, entries.size)
        assertEquals("http://h/dir/stream/1.mp3", entries[0].url)
    }

    @Test
    fun parseM3u_dotDotRelative_resolved() {
        val content = "#EXTM3U\n#EXTINF:-1,X\n../x.mp3"
        val entries = PlaylistParser.parse(content, "http://h/dir/list.m3u")
        assertEquals("http://h/x.mp3", entries[0].url)
    }

    @Test
    fun parseM3u_uppercaseScheme_preserved() {
        val content = "#EXTM3U\nHTTP://Example.com/A.MP3"
        val entries = PlaylistParser.parse(content, "")
        assertEquals("HTTP://Example.com/A.MP3", entries[0].url)
    }

    @Test
    fun parseM3u_duplicateUrls_keptAsIs() {
        val content = "#EXTM3U\nhttp://a/1.mp3\nhttp://a/1.mp3"
        assertEquals(2, PlaylistParser.parse(content, "").size)
    }

    @Test
    fun parsePls_uppercaseKeys_parses() {
        val content = "[playlist]\nFILE1=http://a/1.mp3\nTITLE1=台A\n"
        val entries = PlaylistParser.parse(content, "http://a/x.pls")
        assertEquals(1, entries.size)
        assertEquals("台A", entries[0].name)
        assertEquals("http://a/1.mp3", entries[0].url)
    }

    @Test
    fun parsePls_spaceBeforeEquals_parses() {
        val content = "[playlist]\nFile1 = http://a/1.mp3\nTitle1 = 台A\n"
        val entries = PlaylistParser.parse(content, "")
        assertEquals(1, entries.size)
        assertEquals("http://a/1.mp3", entries[0].url)
    }

    @Test
    fun parsePls_emptyValue_skipped() {
        val content = "[playlist]\nFile1=\nFile2=http://a/2.mp3\n"
        val entries = PlaylistParser.parse(content, "http://a/x.pls")
        assertEquals(1, entries.size)
        assertEquals("http://a/2.mp3", entries[0].url)
    }

    @Test
    fun parsePlain_relativeWithoutBase_dropped() {
        val entries = PlaylistParser.parse("stream/1.mp3\nhttp://a/2.mp3", "")
        assertEquals(1, entries.size)
        assertEquals("http://a/2.mp3", entries[0].url)
    }
}
