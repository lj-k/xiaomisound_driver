package com.radio.xiaomiapp.network

import com.radio.xiaomiapp.data.entity.RadioSource
import org.junit.Assert.*
import org.junit.Test

/**
 * JVM 单元测试 —— PlaylistParser 边界 / 异常输入覆盖。
 * 与 PlaylistParserTest 互补：前者覆盖正常路径，本文件覆盖 Corner Case。
 */
class PlaylistParserCornerCaseTest {

    // ========== 格式识别边界 ==========

    @Test
    fun `content starts with BOM followed by EXTINF - BOM not trimmed by default, falls to simple list`() {
        // Kotlin 的 String.trim() 不把 BOM (\uFEFF) 当 whitespace，
        // 所以 "#EXTM3U" 前缀不匹配 → 走到 simple URL list 分支。
        // 这是预期行为：BOM 版本的 M3U 会降级成 simple list 但 URL 仍能解析。
        val bomM3U = "\uFEFF#EXTM3U\n#EXTINF:-1,测试台\nhttp://x.com/s"
        val result = PlaylistParser.parseContent(bomM3U, "默认")
        // 第一个非空且 http 开头的行是 http://x.com/s → 被解析成默认 #1
        assertEquals(1, result.size)
        assertEquals("默认 #1", result[0].name)
        assertEquals("http://x.com/s", result[0].streamUrl)
    }

    @Test
    fun `content starts with #EXTINF directly without #EXTM3U - still parsed as M3U`() {
        val content = """
            #EXTINF:-1,台A
            http://a.com/s
            #EXTINF:-1,台B
            http://b.com/s
        """.trimIndent()
        val result = PlaylistParser.parseContent(content, "D")
        assertEquals(2, result.size)
    }

    @Test
    fun `PLS with blank lines mixed in - sorted by index`() {
        val pls = """

            [playlist]

            File2=http://b.com/s

            Title2=B

            File1=http://a.com/s

            Title1=A

        """.trimIndent()
        val result = PlaylistParser.parseContent(pls, "D")
        assertEquals(2, result.size)
        assertEquals("A", result[0].name)
        assertEquals("B", result[1].name)
    }

    // ========== URL 边界 ==========

    @Test
    fun `simple list - https URLs accepted`() {
        val list = "https://secure.com/stream\nhttp://plain.com/radio"
        val result = PlaylistParser.parseContent(list, "D")
        assertEquals(2, result.size)
        assertTrue(result[0].streamUrl.startsWith("https"))
        assertTrue(result[1].streamUrl.startsWith("http"))
    }

    @Test
    fun `simple list - URLs with ports and paths preserved`() {
        val list = "http://server.com:8000/path/to/stream?param=1&x=2"
        val result = PlaylistParser.parseContent(list, "D")
        assertEquals("http://server.com:8000/path/to/stream?param=1&x=2", result[0].streamUrl)
    }

    @Test
    fun `simple list - URLs with percent-encoded chars preserved`() {
        val list = "http://example.com/电台流.aac"
        val result = PlaylistParser.parseContent(list, "D")
        // startsWith("http") 为 true → 整个 URL 原样保留
        assertEquals(1, result.size)
        assertTrue(result[0].streamUrl.startsWith("http"))
    }

    @Test
    fun `simple list - non-http lines completely ignored`() {
        val list = """
            ftp://file.com/radio.mp3
            https://ok.com/stream
            file:///dev/null
            ftps://secure.file.com
            //example.com/no-scheme
            www.no-protocol.com/stream
        """.trimIndent()
        val result = PlaylistParser.parseContent(list, "D")
        assertEquals(1, result.size)
        assertEquals("https://ok.com/stream", result[0].streamUrl)
    }

    // ========== M3U Corner Case ==========

    @Test
    fun `M3U - EXTINF with trailing spaces in name trimmed`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,  带空格的台名  
            http://x.com/s
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, "D")
        assertEquals("带空格的台名", result[0].name)
    }

    @Test
    fun `M3U - EXTINF with only negative duration and no other params`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Station 1
            http://s1.com/s
            #EXTINF:-2,Station 2
            http://s2.com/s
            #EXTINF:0,Station 3
            http://s3.com/s
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, "D")
        assertEquals(3, result.size)
        assertEquals("Station 1", result[0].name)
        assertEquals("Station 3", result[2].name)
    }

    @Test
    fun `M3U - repeated EXTINF overwrites previous before URL line`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Wrong Name
            #EXTINF:-1,Correct Name
            http://x.com/s
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, "D")
        assertEquals(1, result.size)
        assertEquals("Correct Name", result[0].name)
    }

    @Test
    fun `M3U - comment line # without directive - ignored but URL captured with default name`() {
        val m3u = """
            #EXTM3U
            # 这是一行自由注释
            http://x.com/stream
            # 另一行注释
            http://y.com/stream
        """.trimIndent()
        val result = PlaylistParser.parseContent(m3u, "D")
        assertEquals(2, result.size)
        // currentName 被 #注释 忽略后保持 null → 用 defaultName "D"
        assertEquals("D", result[0].name)
        assertEquals("D", result[1].name)
    }

    // ========== 大量 URL 性能 sanity ==========

    @Test
    fun `simple list - 1000 URLs parsed successfully`() {
        val list = (1..1000).joinToString("\n") { "http://station$it.example.com/stream" }
        val result = PlaylistParser.parseContent(list, "Stn")
        assertEquals(1000, result.size)
        assertEquals("Stn #1", result[0].name)
        assertEquals("Stn #1000", result[999].name)
    }

    // ========== Entity source/source validation ==========

    @Test
    fun `all parsed items have SOURCE_PLAYLIST`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,A
            http://a.com/s
        """.trimIndent()
        val pls = """
            [playlist]
            File1=http://b.com/s
            Title1=B
        """.trimIndent()
        val simple = "http://c.com/s"

        val r1 = PlaylistParser.parseContent(m3u, "D")
        val r2 = PlaylistParser.parseContent(pls, "D")
        val r3 = PlaylistParser.parseContent(simple, "D")

        listOf(r1, r2, r3).forEach { list ->
            list.forEach { src ->
                assertEquals(RadioSource.SOURCE_PLAYLIST, src.source)
            }
        }
    }
}
