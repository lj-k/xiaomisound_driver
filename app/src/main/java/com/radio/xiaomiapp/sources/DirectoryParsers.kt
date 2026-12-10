package com.radio.xiaomiapp.sources

import com.radio.xiaomiapp.core.log.AppLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * 目录型音源解析（Icecast / SomaFM），纯函数便于单测
 * 版本：0.1.2
 */
object DirectoryParsers {

    private val ENTRY_REGEX = Regex("<entry\\b[^>]*>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
    private val CDATA_REGEX = Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL)

    fun parseIcecast(
        xml: String,
        provider: String = "icecast",
        limit: Int = 500
    ): List<StationDraft> {
        val result = mutableListOf<StationDraft>()
        for (match in ENTRY_REGEX.findAll(xml)) {
            if (result.size >= limit) break
            val body = match.groupValues[1]
            val name = tag(body, "server_name")
            val url = tag(body, "listen_url")
            if (name.isBlank() || !url.startsWith("http")) continue
            val genre = tag(body, "genre")
            val bitrate = tag(body, "bitrate").toIntOrNull() ?: 0
            val type = tag(body, "server_type")
            result += StationDraft(
                name = name.take(120),
                streamUrl = url,
                genre = genre.ifBlank { null },
                tags = genre.ifBlank { null },
                provider = provider,
                streamFormat = when {
                    type.contains("mpeg", true) -> "MP3"
                    type.contains("aac", true) -> "AAC"
                    type.contains("ogg", true) -> "OGG"
                    else -> type.ifBlank { null }
                },
                bitrate = bitrate,
                codec = type.ifBlank { null }
            )
        }
        return result
    }

    /**
     * Icecast YP 是持续输出的大文件：最多读取 maxBytes 或 maxMillis 后解析，
     * 不等待流结束；截断只会丢失末尾未闭合的 entry。
     */
    fun parseIcecastStream(
        input: InputStream,
        provider: String = "icecast",
        maxBytes: Int = 2_000_000,
        maxMillis: Long = 25_000,
        limit: Int = 300
    ): List<StationDraft> {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        val start = System.currentTimeMillis()
        try {
            while (output.size() < maxBytes && System.currentTimeMillis() - start < maxMillis) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
        } catch (e: Exception) {
            AppLog.w("DirectoryParsers", "Icecast 读取提前结束：${e.message}")
        }
        val list = parseIcecast(String(output.toByteArray(), Charsets.UTF_8), provider, limit)
        AppLog.i("DirectoryParsers", "Icecast 读取 ${output.size()} 字节，解析 ${list.size} 条")
        return list
    }

    fun parseSomaFm(json: String, provider: String = "somafm"): List<StationDraft> {
        val result = mutableListOf<StationDraft>()
        runCatching {
            val channels = JSONObject(json).optJSONArray("channels") ?: JSONArray()
            for (i in 0 until channels.length()) {
                val channel = channels.optJSONObject(i) ?: continue
                val playlists = channel.optJSONArray("playlists") ?: JSONArray()
                val url = (0 until playlists.length())
                    .map { playlists.optJSONObject(it)?.optString("url").orEmpty() }
                    .firstOrNull { it.startsWith("http") } ?: continue
                result += StationDraft(
                    name = channel.optString("title").ifBlank { "SomaFM" },
                    streamUrl = url,
                    country = "United States",
                    language = "english",
                    genre = channel.optString("genre").ifBlank { "eclectic" },
                    tags = channel.optString("genre").takeIf { it.isNotBlank() },
                    logoUrl = channel.optString("image").takeIf { it.isNotBlank() },
                    website = "https://somafm.com",
                    description = channel.optString("description").takeIf { it.isNotBlank() },
                    provider = provider,
                    streamFormat = "MP3"
                )
            }
        }.onFailure { AppLog.e("DirectoryParsers", "SomaFM JSON 解析失败", it) }
        return result
    }

    private fun tag(body: String, name: String): String {
        val match = Regex("<$name\\b[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(body) ?: return ""
        var text = match.groupValues[1]
        CDATA_REGEX.find(text)?.let { text = it.groupValues[1] }
        return unescape(text.trim())
    }

    private fun unescape(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace(Regex("&#x([0-9a-fA-F]+);")) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: ""
        }
        .replace(Regex("&#(\\d+);")) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: ""
        }
}
