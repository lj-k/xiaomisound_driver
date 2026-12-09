package com.radio.xiaomiapp.network

import android.util.Log
import com.google.gson.Gson
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/**
 * 网络收音机音频源数据源
 * version: 0.0.1
 * 
 * 支持从多个开源项目和网站抓取/API获取收音机列表
 * - Radio Browser API (https://de1.api.radio-browser.info)
 * - SHOUTcast API
 * - Open Directory Project
 */
class RadioSourceFetcher {

    companion object {
        private const val TAG = "RadioSourceFetcher"
        
        // Radio Browser API
        private const val RADIO_BROWSER_API = "https://de1.api.radio-browser.info/json/stations"
        
        // SHOUTcast
        private const val SHOUTCAST_API = "https://directory.shoutcast.com/api/v1/stations"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    /**
     * 从Radio Browser API获取电台列表
     * 支持按国家、语言、标签筛选
     */
    suspend fun fetchFromRadioBrowser(
        country: String? = null,
        language: String? = null,
        tag: String? = null,
        limit: Int = 100
    ): List<RadioSource> = withContext(Dispatchers.IO) {
        val sources = mutableListOf<RadioSource>()
        
        try {
            val url = buildString {
                append(RADIO_BROWSER_API)
                append("/search?limit=$limit")
                if (country != null) append("&country=${java.net.URLEncoder.encode(country, "UTF-8")}")
                if (language != null) append("&language=${java.net.URLEncoder.encode(language, "UTF-8")}")
                if (tag != null) append("&tag=${java.net.URLEncoder.encode(tag, "UTF-8")}")
                append("&hidebroken=true")
            }

            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()

            if (response.isSuccessful) {
                val body = response.body?.string() ?: return@withContext emptyList()
                val jsonArray = JSONArray(body)

                for (i in 0 until jsonArray.length()) {
                    try {
                        val json = jsonArray.getJSONObject(i)
                        val source = RadioSource(
                            name = json.optString("name", "Unknown"),
                            streamUrl = json.optString("url_resolved", json.optString("url", "")),
                            description = json.optString("description", null).takeIf { it.isNotBlank() },
                            website = json.optString("homepage", null).takeIf { it.isNotBlank() },
                            iconUrl = json.optString("favicon", null).takeIf { it.isNotBlank() },
                            category = json.optJSONArray("tags")?.let { tags ->
                                if (tags.length() > 0) tags.getString(0) else null
                            },
                            language = json.optString("language", null).takeIf { it.isNotBlank() },
                            country = json.optString("country", null).takeIf { it.isNotBlank() },
                            source = RadioSource.SOURCE_RADIO_BROWSER
                        )
                        if (source.streamUrl.isNotBlank()) {
                            sources.add(source)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Parse station failed", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Radio Browser fetch failed", e)
        }

        sources
    }

    /**
     * 从Radio Browser获取热门电台
     */
    suspend fun fetchPopularStations(limit: Int = 50): List<RadioSource> {
        return fetchFromRadioBrowser(limit = limit)
    }

    /**
     * 从Radio Browser获取中文电台
     */
    suspend fun fetchChineseStations(limit: Int = 100): List<RadioSource> {
        return fetchFromRadioBrowser(language = "chinese", limit = limit)
    }

    /**
     * 从Radio Browser获取特定标签的电台
     */
    suspend fun fetchByTag(tag: String, limit: Int = 50): List<RadioSource> {
        return fetchFromRadioBrowser(tag = tag, limit = limit)
    }

    /**
     * 从SHOUTcast API获取电台
     */
    suspend fun fetchFromShoutcast(limit: Int = 50): List<RadioSource> = withContext(Dispatchers.IO) {
        val sources = mutableListOf<RadioSource>()
        
        try {
            val url = "$SHOUTCAST_API?limit=$limit&order=popularity"
            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()

            if (response.isSuccessful) {
                val body = response.body?.string() ?: return@withContext emptyList()
                // SHOUTcast返回格式不同，需要适配解析
                val json = org.json.JSONObject(body)
                val stations = json.optJSONArray("stations") ?: json.optJSONArray("data") ?: return@withContext emptyList()

                for (i in 0 until stations.length()) {
                    try {
                        val station = stations.getJSONObject(i)
                        val source = RadioSource(
                            name = station.optString("name", "Unknown"),
                            streamUrl = station.optString("stream_url", ""),
                            description = station.optString("description", null).takeIf { it.isNotBlank() },
                            iconUrl = station.optString("logo", null).takeIf { it.isNotBlank() },
                            category = station.optString("genre", null).takeIf { it.isNotBlank() },
                            source = RadioSource.SOURCE_SHOUTCAST
                        )
                        if (source.streamUrl.isNotBlank()) {
                            sources.add(source)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Parse SHOUTcast station failed", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "SHOUTcast fetch failed", e)
        }

        sources
    }

    /**
     * 检测音频源连接可行性
     * 通过HEAD请求或短时长GET请求测试
     */
    suspend fun checkConnection(url: String, timeoutMs: Long = 5000): Boolean = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()

            val request = Request.Builder()
                .url(url)
                .head()
                .build()

            val response = client.newCall(request).execute()
            response.isSuccessful || response.code in listOf(200, 201, 301, 302, 304)
        } catch (e: Exception) {
            // HEAD可能不被支持，尝试GET
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .build()

                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                val response = client.newCall(request).execute()
                response.isSuccessful
            } catch (e2: Exception) {
                false
            }
        }
    }
}
