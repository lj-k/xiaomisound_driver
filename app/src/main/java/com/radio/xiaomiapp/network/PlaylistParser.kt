package com.radio.xiaomiapp.network

import android.util.Log
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * PLS/M3U/M3U8 播放列表解析器
 * version: 0.0.1
 */
object PlaylistParser {

    private const val TAG = "PlaylistParser"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /**
     * 从URL下载并解析播放列表
     */
    suspend fun parsePlaylist(url: String, defaultName: String? = null): List<RadioSource> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).build()
                val response = client.newCall(request).execute()

                if (!response.isSuccessful) return@withContext emptyList()

                val content = response.body?.string() ?: return@withContext emptyList()
                parseContent(content, url, defaultName)
            } catch (e: Exception) {
                Log.e(TAG, "Parse playlist failed", e)
                emptyList()
            }
        }

    /**
     * 解析播放列表文本内容
     */
    fun parseContent(content: String, baseUrl: String = "", defaultName: String? = null): List<RadioSource> {
        // 判断格式
        val trimmed = content.trim()

        return when {
            trimmed.startsWith("#EXTM3U") -> parseM3U(content, defaultName)
            trimmed.contains("[playlist]") -> parsePLS(content, defaultName)
            else -> parseSimpleList(content, defaultName)
        }
    }

    private fun parseM3U(content: String, defaultName: String?): List<RadioSource> {
        val sources = mutableListOf<RadioSource>()
        val lines = content.lines()

        var currentName: String? = defaultName
        var currentGroup: String? = null

        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXTINF:") -> {
                    // #EXTINF: -1, Station Name
                    val info = trimmed.removePrefix("#EXTINF:")
                    val parts = info.split(",").map { it.trim() }
                    currentName = if (parts.size > 1) parts.last() else defaultName
                }
                trimmed.startsWith("#EXTGRP:") -> {
                    currentGroup = trimmed.removePrefix("#EXTGRP:").trim()
                }
                trimmed.startsWith("#") -> {
                    // 其他EXT标签
                }
                trimmed.isNotEmpty() && (trimmed.startsWith("http") || trimmed.startsWith("rtmp") ||
                        trimmed.startsWith("rtsp") || trimmed.startsWith("mms")) -> {
                    sources.add(
                        RadioSource(
                            name = currentName ?: "Unknown Station",
                            streamUrl = trimmed,
                            category = currentGroup,
                            source = RadioSource.SOURCE_MANUAL
                        )
                    )
                    currentName = defaultName
                }
            }
        }

        return sources
    }

    private fun parsePLS(content: String, defaultName: String?): List<RadioSource> {
        val sources = mutableListOf<RadioSource>()
        val lines = content.lines()

        var fileIndex = 0
        val files = mutableMapOf<Int, String>()
        val titles = mutableMapOf<Int, String>()

        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("File") -> {
                    val eqIndex = trimmed.indexOf('=')
                    if (eqIndex > 0) {
                        val index = trimmed.substring(4, eqIndex).toIntOrNull() ?: 0
                        files[index] = trimmed.substring(eqIndex + 1).trim()
                    }
                }
                trimmed.startsWith("Title") -> {
                    val eqIndex = trimmed.indexOf('=')
                    if (eqIndex > 0) {
                        val index = trimmed.substring(5, eqIndex).toIntOrNull() ?: 0
                        titles[index] = trimmed.substring(eqIndex + 1).trim()
                    }
                }
            }
        }

        // 合并
        files.forEach { (index, url) ->
            sources.add(
                RadioSource(
                    name = titles[index] ?: defaultName ?: "Unknown Station",
                    streamUrl = url,
                    source = RadioSource.SOURCE_MANUAL
                )
            )
        }

        return sources
    }

    private fun parseSimpleList(content: String, defaultName: String?): List<RadioSource> {
        return content.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .filter { it.startsWith("http") || it.startsWith("rtmp") || it.startsWith("rtsp") }
            .mapIndexed { index, url ->
                RadioSource(
                    name = defaultName ?: "Station ${index + 1}",
                    streamUrl = url,
                    source = RadioSource.SOURCE_MANUAL
                )
            }
    }
}
