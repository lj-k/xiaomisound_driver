package com.radio.xiaomiapp.core.program

import com.radio.xiaomiapp.core.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 节目单抓取：网络电台没有统一的公开 EPG 接口，这里抓取电台官网/节目单页，
 * 提取含时间的节目条目。抓取失败时由界面提示改为打开原网页。
 * 版本：0.1.5
 */
object ProgramGuideFetcher {

    private const val TAG = "ProgramGuide"
    private const val MAX_CHARS = 1200

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class Guide(
        val url: String,
        val text: String,
        val fetchedAt: Long = System.currentTimeMillis()
    )

    private val SCRIPT_STYLE = Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>")
    private val COMMENT = Regex("(?s)<!--.*?-->")
    private val BLOCK_TAG = Regex("(?i)</?(p|div|br|li|tr|h[1-6]|section|article|td|th)[^>]*>")
    private val ANY_TAG = Regex("(?s)<[^>]+>")
    private val ENTITIES = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">",
        "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'"
    )
    private val TIME_LINE = Regex("\\d{1,2}\\s*[:：]\\s*\\d{2}")
    private val GUIDE_HINT = Regex("节目|预告|播出|直播|时间表|schedule|program", RegexOption.IGNORE_CASE)
    private val ANCHOR = Regex("(?is)<a[^>]+href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
    private val SCHEDULE_HINT = Regex("节目单|节目表|节目预告|播出时间|时间表|schedule", RegexOption.IGNORE_CASE)

    suspend fun fetch(url: String): Result<Guide> = withContext(Dispatchers.IO) {
        runCatching {
            val html = get(url)
            var guideUrl = url
            var text = extract(html)
            if (text.isBlank()) {
                // 首页没有节目表时，尝试跟随“节目单/节目表”入口抓取二级页面
                val link = findScheduleLink(html, url)
                if (link != null) {
                    val second = runCatching { get(link) }.getOrNull()
                    if (second != null) {
                        val secondText = extract(second)
                        if (secondText.isNotBlank()) {
                            guideUrl = link
                            text = secondText
                        }
                    }
                }
            }
            if (text.isBlank()) error("页面未找到可解析的节目时间")
            Guide(url = guideUrl, text = text)
        }.onFailure {
            AppLog.w(TAG, "节目单抓取失败 $url: ${it.message}")
        }
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) XiaomiRadio")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string().orEmpty().also {
                if (it.isBlank()) error("页面为空")
            }
        }
    }

    fun findScheduleLink(html: String, baseUrl: String): String? {
        ANCHOR.findAll(html).forEach { match ->
            val href = match.groupValues[1].trim()
            val label = match.groupValues[2].replace(ANY_TAG, " ")
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript", true)) {
                return@forEach
            }
            if (SCHEDULE_HINT.containsMatchIn(href) || SCHEDULE_HINT.containsMatchIn(label)) {
                val resolved = runCatching { java.net.URL(java.net.URL(baseUrl), href).toString() }
                    .getOrNull()
                if (resolved != null && resolved.startsWith("http", true)) return resolved
            }
        }
        return null
    }

    /** 从 HTML 中提取节目条目；优先保留含时间的行 */
    fun extract(html: String): String {
        var text = html
            .replace(COMMENT, " ")
            .replace(SCRIPT_STYLE, " ")
            .replace(BLOCK_TAG, "\n")
            .replace(ANY_TAG, " ")
        ENTITIES.forEach { (k, v) -> text = text.replace(k, v) }
        val lines = text.split('\n')
            .map { it.replace(Regex("[ \\t\\u00a0]+"), " ").trim() }
            .filter { it.length in 2..160 }

        val timed = lines.filter { TIME_LINE.containsMatchIn(it) && (GUIDE_HINT.containsMatchIn(it) || it.length < 80) }
        val picked = if (timed.isNotEmpty()) timed else lines.filter { GUIDE_HINT.containsMatchIn(it) }
        val result = StringBuilder()
        var last = ""
        for (line in picked) {
            if (line == last) continue
            if (result.length + line.length > MAX_CHARS) break
            result.append(line).append('\n')
            last = line
        }
        return result.toString().trim()
    }
}
