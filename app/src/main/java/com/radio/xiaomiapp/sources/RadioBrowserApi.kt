package com.radio.xiaomiapp.sources

import com.radio.xiaomiapp.core.log.AppLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Radio Browser API 封装（POST 搜索更稳定）
 * 版本：0.1.4
 */
class RadioBrowserApi {

    companion object {
        private const val TAG = "RadioBrowserApi"
        // 实测 de1/de2 偶发超时或 DNS 失败，增加公共镜像提高成功率
        private val FALLBACK_HOSTS = listOf(
            "de1.api.radio-browser.info",
            "de2.api.radio-browser.info",
            "all.api.radio-browser.info",
            "nl1.api.radio-browser.info",
            "at1.api.radio-browser.info"
        )

        @Volatile
        private var cachedHost: String? = null

        @Volatile
        private var dnsBlockedUntil: Long = 0L
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    data class Query(
        val name: String? = null,
        val countryCode: String? = null,
        val language: String? = null,
        val tag: String? = null,
        val limit: Int = 300,
        val order: String = "clickcount",
        val reverse: Boolean = true,
        val hideBroken: Boolean = true
    )

    suspend fun search(query: Query): List<StationDraft> {
        // 连续 DNS 失败时短暂熔断，避免一次更新里几十次重复解析
        if (System.currentTimeMillis() < dnsBlockedUntil) {
            AppLog.w(TAG, "DNS 熔断中，跳过本次 Radio Browser 请求")
            return emptyList()
        }
        val hosts = buildList {
            cachedHost?.let { add(it) }
            addAll(FALLBACK_HOSTS)
        }.distinct()

        var dnsFailure = false
        for (host in hosts) {
            val result = runCatching { postSearch(host, query) }
            if (result.isSuccess) {
                val list = result.getOrThrow()
                cachedHost = host
                AppLog.i(TAG, "Radio Browser 搜索成功 host=$host count=${list.size}")
                return list
            } else {
                val error = result.exceptionOrNull()
                if (isDnsFailure(error)) dnsFailure = true
                if (host == cachedHost) cachedHost = null
                AppLog.w(TAG, "Radio Browser 失败 host=$host: ${error?.message}")
            }
        }
        if (dnsFailure) {
            dnsBlockedUntil = System.currentTimeMillis() + 20_000
            AppLog.w(TAG, "Radio Browser 全部主机 DNS 失败，20 秒内暂停重试")
        }
        return emptyList()
    }

    private fun isDnsFailure(error: Throwable?): Boolean {
        var current = error
        while (current != null) {
            if (current is java.net.UnknownHostException) return true
            current = current.cause
        }
        return false
    }

    private fun postSearch(host: String, query: Query): List<StationDraft> {
        val payload = JSONObject().apply {
            put("limit", query.limit.coerceIn(1, 2000))
            put("hidebroken", query.hideBroken)
            put("order", query.order)
            put("reverse", query.reverse)
            query.countryCode?.let { put("countrycode", it) }
            query.language?.let { put("language", it) }
            query.tag?.let { put("tagList", it) }
            query.name?.let { put("name", it) }
        }

        val request = Request.Builder()
            .url("https://$host/json/stations/search")
            .header("User-Agent", "XiaomiRadio/0.1.0")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val body = response.body?.string() ?: return emptyList()
            return parseStations(JSONArray(body), "radio_browser")
        }
    }

    fun parseStations(array: JSONArray, provider: String): List<StationDraft> {
        val result = mutableListOf<StationDraft>()
        for (i in 0 until array.length()) {
            runCatching {
                val item = array.getJSONObject(i)
                val url = item.optString("url_resolved").ifBlank { item.optString("url") }
                if (url.isBlank()) return@runCatching
                val tags = item.optString("tags").takeIf { it.isNotBlank() }
                val codec = item.optString("codec").takeIf { it.isNotBlank() }
                val hls = item.optInt("hls", 0) == 1 || url.contains(".m3u8", true)
                result += StationDraft(
                    name = item.optString("name").ifBlank { "未命名电台" },
                    streamUrl = url,
                    country = item.optString("country").takeIf { it.isNotBlank() },
                    language = item.optString("language").takeIf { it.isNotBlank() },
                    genre = tags?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                    tags = tags,
                    logoUrl = item.optString("favicon").takeIf { it.isNotBlank() },
                    website = item.optString("homepage").takeIf { it.isNotBlank() },
                    provider = provider,
                    streamFormat = if (hls) "HLS" else codec,
                    bitrate = item.optInt("bitrate", 0),
                    codec = codec
                )
            }.onFailure { AppLog.w(TAG, "解析电台失败", it) }
        }
        return result
    }
}
