package com.radio.xiaomiapp.network

import com.radio.xiaomiapp.data.entity.RadioSource
import org.junit.Assert.*
import org.junit.Test

/**
 * JVM 单元测试 —— 仅覆盖 PlaylistParser 的纯文本解析逻辑，
 * 不涉及 OkHttp 网络下载。
 */
class PlaylistParserTest {

    // ======================== M3U 格式 ========================

    @Test
    fun `parseContent - M3U with EXTINF - extracts all stations`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,北京音乐广播 97.4
            http://stream.example.com:8000/music.mp3
            #EXTINF:-1,中央人民广播电台 新闻
            http://news.example.com/stream
            #EXTINF:-1,empty
            http://empty.example.com/stream
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, defaultName = "默认台")
        assertEquals(3, result.size)
        assertEquals("北京音乐广播 97.4", result[0].name)
        assertEquals("http://stream.example.com:8000/music.mp3", result[0].streamUrl)
        assertEquals(RadioSource.SOURCE_PLAYLIST, result[0].source)
        assertEquals("中央人民广播电台 新闻", result[1].name)
    }

    @Test
    fun `parseContent - M3U EXTINF missing name - falls back to default`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,
            http://a.com/stream
            #EXTINF:-1,No Comma Here
            http://b.com/stream
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, defaultName = "Def")
        assertEquals(2, result.size)
        // 空名字会被 defaultName 替换
        assertEquals("Def", result[0].name)
        // 有内容的 EXTINF 正常解析
        assertEquals("No Comma Here", result[1].name)
    }

    @Test
    fun `parseContent - M3U comments and directives ignored`() {
        val m3u = """
            #EXTM3U
            #EXT-X-VERSION:3
            # some comment
            #EXTINF:-1,Only One
            http://one.com/stream
            #EXTINF:-2,Another
            #EXTGRP:group1
            http://two.com/stream
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, defaultName = "D")
        assertEquals(2, result.size)
        assertEquals("Only One", result[0].name)
        assertEquals("Another", result[1].name)
    }

    // ======================== PLS 格式 ========================

    @Test
    fun `parseContent - PLS format - works with playlist header`() {
        val pls = """
            [playlist]
            File1=http://example.com/stream1.mp3
            Title1=Station One
            File2=http://example.com/stream2.mp3
            Title2=Station Two
            NumberOfEntries=2
        """.trimIndent()
        val result = PlaylistParser.parseContent(pls, defaultName = "D")
        assertEquals(2, result.size)
        assertEquals("Station One", result[0].name)
        assertEquals("http://example.com/stream2.mp3", result[1].streamUrl)
        assertEquals(RadioSource.SOURCE_PLAYLIST, result[0].source)
    }

    @Test
    fun `parseContent - PLS missing Title - falls back to default`() {
        val pls = """
            [playlist]
            File1=http://a.com/stream
            File2=http://b.com/stream
            Title2=Named
        """.trimIndent()
        val result = PlaylistParser.parseContent(pls, defaultName = "X")
        assertEquals(2, result.size)
        assertEquals("X", result[0].name)
        assertEquals("Named", result[1].name)
    }

    @Test
    fun `parseContent - PLS sorted by index`() {
        // 故意乱序输入，验证按 idx 排序输出
        val pls = """
            [playlist]
            File3=http://c.com/s
            Title3=Third
            File1=http://a.com/s
            Title1=First
            File2=http://b.com/s
            Title2=Second
        """.trimIndent()
        val result = PlaylistParser.parseContent(pls, defaultName = "D")
        assertEquals(3, result.size)
        assertEquals("First", result[0].name)
        assertEquals("Second", result[1].name)
        assertEquals("Third", result[2].name)
    }

    // ======================== 简单 URL 列表 ========================

    @Test
    fun `parseContent - simple URL list - skips non-URL lines`() {
        val list = """
            # comment line
            http://a.com/stream
            another comment
            http://b.com/radio
            not a url
        """.trimIndent()
        val result = PlaylistParser.parseContent(list, defaultName = "Default Radio")
        assertEquals(2, result.size)
        // 简单列表模式下 name = "$defaultName #${i+1}" —— 带序号
        assertEquals("Default Radio #1", result[0].name)
        assertEquals("http://a.com/stream", result[0].streamUrl)
        assertEquals("Default Radio #2", result[1].name)
    }

    @Test
    fun `parseContent - simple URL list - only http matched`() {
        // 源码 filter: it.startsWith("http") —— rtmp/rtsp 都不会被匹配
        val list = """
            http://ok.com/stream
            https://secure.com/radio
            rtmp://ignored.com/live
            ftp://ignored.com/file
        """.trimIndent()
        val result = PlaylistParser.parseContent(list, defaultName = "D")
        assertEquals(2, result.size)
        assertTrue(result[0].streamUrl.startsWith("http"))
        assertTrue(result[1].streamUrl.startsWith("https"))
    }

    @Test
    fun `parseContent - simple URL list - default name applied`() {
        val list = "http://solo.com/stream"
        val result = PlaylistParser.parseContent(list, defaultName = "Solo")
        assertEquals(1, result.size)
        assertEquals("Solo #1", result[0].name)
    }

    // ======================== 空 / 边界情况 ========================

    @Test
    fun `parseContent - empty content - returns empty list`() {
        assertEquals(0, PlaylistParser.parseContent("", defaultName = "D").size)
        assertEquals(0, PlaylistParser.parseContent("   \n\n  ", defaultName = "D").size)
        assertEquals(0, PlaylistParser.parseContent("#EXTM3U\n# no URLs here", defaultName = "D").size)
    }

    @Test
    fun `parseContent - M3U no URLs - empty`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Just A Name
            # no url follows
        """.trimIndent()
        assertEquals(0, PlaylistParser.parseContent(m3u, defaultName = "D").size)
    }

    @Test
    fun `parseContent - PLS with no File entries - empty`() {
        val pls = """
            [playlist]
            Title1=No File
            NumberOfEntries=0
        """.trimIndent()
        assertEquals(0, PlaylistParser.parseContent(pls, defaultName = "D").size)
    }

    // ======================== 实体字段验证 ========================

    @Test
    fun `parseContent - produced RadioSource has correct defaults`() {
        val result = PlaylistParser.parseContent("http://x.com/s", defaultName = "D")
        val src = result[0]
        assertEquals(0L, src.id)         // Room 主键 autoGenerate 默认 0
        assertNull(src.description)
        assertNull(src.website)
        assertFalse(src.isFavorite)
        assertEquals(RadioSource.STATUS_UNTESTED, src.connectionStatus)
        assertNull(src.lastCheckedAt)
    }
}
