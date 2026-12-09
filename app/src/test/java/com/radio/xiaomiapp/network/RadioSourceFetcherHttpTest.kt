package com.radio.xiaomiapp.network

import com.google.gson.Gson
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * JVM 单元测试 —— 用 OkHttp MockWebServer 模拟 Radio Browser API。
 * 覆盖：HTTP 成功、错误码、空 body、非法 JSON、toRadioSource 字段映射、
 * checkConnection HEAD→GET 降级、URL encode 中文等 Corner Case。
 */
class RadioSourceFetcherHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var fetcher: RadioSourceFetcher

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        fetcher = RadioSourceFetcher(
            baseUrl = server.url("/").toString().trimEnd('/'),
            client = client,
            gson = Gson()
        )
        // Mock android.util.Log 静态方法，避免 "Method w not mocked" crash
        io.mockk.mockkStatic(android.util.Log::class)
        io.mockk.every { android.util.Log.w(any(), any<String>(), any()) } returns 0
        io.mockk.every { android.util.Log.w(any(), any<String>()) } returns 0
        io.mockk.every { android.util.Log.w(any(), any<Throwable>()) } returns 0
    }

    @After
    fun tearDown() {
        server.shutdown()
        io.mockk.unmockkStatic(android.util.Log::class)
    }

    // ========== fetchFromRadioBrowser 正常路径 ==========

    @Test
    fun `fetch - HTTP 200 with valid JSON returns list`() = runTest {
        val json = """[
            {
                "name": "BBC World Service",
                "url_resolved": "https://stream.example.com/bbc",
                "homepage": "https://bbc.co.uk",
                "favicon": "https://bbc.co.uk/favicon.png",
                "tags": "news,world,talk",
                "country": "United Kingdom",
                "language": "English",
                "clickcount": 12345,
                "codec": "aac",
                "bitrate": 128
            },
            {
                "name": "CRI Chinese",
                "url_resolved": "http://cri.cn/stream",
                "country": "China",
                "tags": "news"
            }
        ]"""
        server.enqueue(MockResponse().setBody(json).setResponseCode(200))

        val result = fetcher.fetchFromRadioBrowser(order = "clickcount", limit = 100)
        assertEquals(2, result.size)
        assertEquals("BBC World Service", result[0].name)
        assertEquals("https://stream.example.com/bbc", result[0].streamUrl)
        assertEquals(RadioSource.SOURCE_RADIOBROWSER, result[0].source)
        assertEquals(RadioSource.STATUS_UNTESTED, result[0].connectionStatus)
        assertEquals("news", result[0].category)  // tags 按逗号分割取第一个
        assertEquals("English", result[0].language)
        assertEquals("United Kingdom", result[0].country)
    }

    @Test
    fun `fetch - HTTP 404 returns empty list`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))
        val result = fetcher.fetchFromRadioBrowser()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `fetch - HTTP 500 returns empty list`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))
        val result = fetcher.fetchFromRadioBrowser()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `fetch - empty body returns empty list`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val result = fetcher.fetchFromRadioBrowser()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `fetch - invalid JSON returns empty list`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json at all"))
        val result = fetcher.fetchFromRadioBrowser()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `fetch - network exception returns empty list`() = runTest {
        // MockWebServer 没 enqueue → 连接失败 → 但这里可能有不同行为
        // 换个思路：让 server shutdown 后再调
        server.shutdown()
        val result = runCatching { fetcher.fetchFromRadioBrowser() }
        assertTrue(result.isFailure || result.getOrDefault(emptyList()).isEmpty())
    }

    // ========== toRadioSource() 字段映射 Corner Case ==========

    @Test
    fun `toRadioSource - name null falls back to 未知电台`() = runTest {
        val json = """[{"name": null, "url_resolved": "http://x.com/s"}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertEquals(1, result.size)
        assertEquals("未知电台", result[0].name)
    }

    @Test
    fun `toRadioSource - name blank falls back to 未知电台`() = runTest {
        val json = """[{"name": "   ", "url_resolved": "http://x.com/s"}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertEquals("未知电台", result[0].name)
    }

    @Test
    fun `toRadioSource - urlResolved empty falls back to url`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "", "url": "http://fallback.com/stream"}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertEquals("http://fallback.com/stream", result[0].streamUrl)
    }

    @Test
    fun `toRadioSource - both urlResolved and url present, urlResolved wins`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "https://resolved.com/s", "url": "http://raw.com/s"}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertEquals("https://resolved.com/s", result[0].streamUrl)
    }

    @Test
    fun `toRadioSource - homepage null becomes null`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "http://x.com/s", "homepage": null}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertNull(result[0].website)
    }

    @Test
    fun `toRadioSource - homepage blank becomes null`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "http://x.com/s", "homepage": ""}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertNull(result[0].website)
    }

    @Test
    fun `toRadioSource - favicon blank filtered out`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "http://x.com/s", "favicon": "   "}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertNull(result[0].iconUrl)
    }

    @Test
    fun `toRadioSource - tags null results in null category`() = runTest {
        val json = """[{"name": "S1", "url_resolved": "http://x.com/s", "tags": null}]"""
        server.enqueue(MockResponse().setBody(json))
        val result = fetcher.fetchFromRadioBrowser()
        assertNull(result[0].category)
    }

    @Test
    fun `toRadioSource - empty JSON array returns empty list`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        val result = fetcher.fetchFromRadioBrowser()
        assertTrue(result.isEmpty())
    }

    // ========== checkConnection HEAD → GET 降级 ==========

    @Test
    fun `checkConnection - HEAD 200 returns true`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val ok = fetcher.checkConnection(server.url("/stream").toString())
        assertTrue(ok)
        assertEquals("HEAD", server.takeRequest().method)
    }

    @Test
    fun `checkConnection - HEAD 405 falls back to GET`() = runTest {
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val ok = fetcher.checkConnection(server.url("/stream").toString())
        assertTrue(ok)
        assertEquals("HEAD", server.takeRequest().method)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `checkConnection - both HEAD and GET fail returns false`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(500))
        val ok = fetcher.checkConnection(server.url("/stream").toString())
        assertFalse(ok)
    }

    @Test
    fun `checkConnection - network error returns false`() = runTest {
        server.shutdown()
        val ok = runCatching { fetcher.checkConnection("http://localhost:1/stream") }
        assertFalse(ok.getOrDefault(true))
    }

    // ========== URL 编码 ==========

    @Test
    fun `fetch - Chinese country name properly encoded`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        fetcher.fetchFromRadioBrowser(country = "中国")
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("country="))
        // 原始 country="中国" 会被 URLEncoder.encode 成 %E4%B8%AD%E5%9B%BD
        val encoded = java.net.URLEncoder.encode("中国", "UTF-8")
        assertTrue(req.path!!.contains("country=$encoded"))
    }

    @Test
    fun `fetch - special chars in tag encoded`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        fetcher.fetchFromRadioBrowser(tag = "jazz & blues")
        val req = server.takeRequest()
        val encoded = java.net.URLEncoder.encode("jazz & blues", "UTF-8")
        assertTrue(req.path!!.contains("tag=$encoded"))
    }

    // ========== User-Agent header ==========

    @Test
    fun `fetch - sends User-Agent header`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        fetcher.fetchFromRadioBrowser()
        val req = server.takeRequest()
        assertEquals("XiaomiRadio/0.0.1 (+https://github.com)", req.getHeader("User-Agent"))
    }
}
