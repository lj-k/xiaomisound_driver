package com.radio.xiaomiapp.sources

import com.radio.xiaomiapp.core.log.AppLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * M3U / PLS 播放列表解析与地址解析
 * 版本：0.1.0
 */
object PlaylistParser {

    private const val TAG = "PlaylistParser"

    data class Entry(val name: String?, val url: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun isPlaylistUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".m3u") || path.endsWith(".pls")
    }

    /** 解析播放列表文本 */
    fun parse(content: String, baseUrl: String = ""): List<Entry> {
        val trimmed = content.trim()
        return when {
            trimmed.startsWith("#EXTM3U") -> parseM3u(content, baseUrl)
            trimmed.contains("[playlist]", true) -> parsePls(content, baseUrl)
            else -> parsePlain(content, baseUrl)
        }
    }

    /** 若 URL 是 m3u/pls，取第一条可播放地址；否则原样返回 */
    suspend fun resolvePlayableUrl(url: String): String {
        if (!isPlaylistUrl(url)) return url
        return runCatching {
            val request = Request.Builder().url(url).header("User-Agent", "XiaomiRadio/0.1.0").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return url
                val text = response.body?.string() ?: return url
                parse(text, url).firstOrNull()?.url ?: url
            }
        }.onFailure {
            AppLog.w(TAG, "解析播放列表失败: $url", it)
        }.getOrDefault(url)
    }

    private fun parseM3u(content: String, baseUrl: String): List<Entry> {
        val result = mutableListOf<Entry>()
        var name: String? = null
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:", true) -> {
                    name = line.substringAfter(',', "").trim().ifBlank { null }
                }
                line.startsWith("#") || line.isEmpty() -> Unit
                line.startsWith("http", true) || line.startsWith("rtmp", true) ||
                    line.startsWith("rtsp", true) || line.startsWith("/") -> {
                    val resolved = absolutize(baseUrl, line)
                    if (resolved != null) result += Entry(name, resolved)
                    name = null
                }
            }
        }
        return result
    }

    private fun parsePls(content: String, baseUrl: String): List<Entry> {
        val files = LinkedHashMap<Int, String>()
        val titles = mutableMapOf<Int, String>()
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            val index = line.substringBefore('=').removePrefix("File").removePrefix("file")
                .removePrefix("Title").removePrefix("title").toIntOrNull() ?: return@forEach
            val value = line.substringAfter('=', "").trim()
            if (line.startsWith("File", true)) files[index] = value
            if (line.startsWith("Title", true)) titles[index] = value
        }
        return files.mapNotNull { (index, path) ->
            absolutize(baseUrl, path)?.let { Entry(titles[index], it) }
        }
    }

    private fun parsePlain(content: String, baseUrl: String): List<Entry> {
        return content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { absolutize(baseUrl, it)?.let { url -> Entry(null, url) } }
            .toList()
    }

    private fun absolutize(baseUrl: String, path: String): String? {
        return runCatching {
            if (path.startsWith("http", true) || path.startsWith("rtsp", true) || path.startsWith("rtmp", true)) {
                path
            } else if (baseUrl.isNotBlank()) {
                URL(URL(baseUrl), path).toString()
            } else {
                null
            }
        }.getOrNull()
    }
}
