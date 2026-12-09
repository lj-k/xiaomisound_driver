package com.radio.xiaomiapp.network

import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 播放列表解析器。
 * 支持 M3U / M3U8 / PLS / 简单 URL 列表四种格式。
 */
object PlaylistParser {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** 从网络下载并解析播放列表。 */
    suspend fun parsePlaylist(url: String, defaultName: String = "网络电台"): List<RadioSource> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val content = resp.body?.string() ?: return@use emptyList()
                    parseContent(content, defaultName)
                }
            }.getOrDefault(emptyList())
        }

    /** 纯函数 —— 解析文本内容。 */
    fun parseContent(content: String, defaultName: String): List<RadioSource> {
        val trimmed = content.trim()
        return when {
            trimmed.startsWith("#EXTM3U") || trimmed.startsWith("#EXTINF") -> parseM3U(content, defaultName)
            trimmed.startsWith("[playlist]") -> parsePLS(content, defaultName)
            else -> parseSimpleUrlList(content, defaultName)
        }
    }

    // ========================== M3U ==========================

    private fun parseM3U(content: String, defaultName: String): List<RadioSource> {
        val out = mutableListOf<RadioSource>()
        val lines = content.lineSequence().map { it.trim() }.filter { it.isNotBlank() }

        var currentName: String? = null
        for (line in lines) {
            when {
                line.startsWith("#EXTINF") -> {
                    // #EXTINF:-1,Station Name
                    val idx = line.indexOf(',')
                    currentName = if (idx >= 0) line.substring(idx + 1).trim() else null
                }
                line.startsWith("#") -> { /* 其他 directive 忽略 */ }
                else -> {
                    val url = line
                    out += RadioSource(
                        name = currentName?.takeIf { it.isNotBlank() } ?: defaultName,
                        streamUrl = url,
                        source = RadioSource.SOURCE_PLAYLIST
                    )
                    currentName = null
                }
            }
        }
        return out
    }

    // ========================== PLS ==========================

    private fun parsePLS(content: String, defaultName: String): List<RadioSource> {
        val out = mutableListOf<RadioSource>()
        val entries = mutableMapOf<Int, MutableMap<String, String>>()
        for (line in content.lineSequence().map { it.trim() }) {
            if ("=" !in line) continue
            val (key, value) = line.substringBefore("=").trim() to line.substringAfter("=").trim()
            val match = Regex("""(File|Title|Length)(\d+)""").find(key) ?: continue
            val (prop, idxStr) = match.destructured
            val idx = idxStr.toInt()
            entries.getOrPut(idx) { mutableMapOf() }[prop] = value
        }
        entries.toSortedMap().values.forEach { e ->
            val url = e["File"] ?: return@forEach
            out += RadioSource(
                name = e["Title"]?.takeIf { it.isNotBlank() } ?: defaultName,
                streamUrl = url,
                source = RadioSource.SOURCE_PLAYLIST
            )
        }
        return out
    }

    // ========================== 纯 URL 列表 ==========================

    private fun parseSimpleUrlList(content: String, defaultName: String): List<RadioSource> {
        val out = mutableListOf<RadioSource>()
        content.lineSequence().map { it.trim() }
            .filter { it.isNotBlank() && it.startsWith("http") }
            .forEachIndexed { i, url ->
                out += RadioSource(
                    name = "$defaultName #${i + 1}",
                    streamUrl = url,
                    source = RadioSource.SOURCE_PLAYLIST
                )
            }
        return out
    }
}
