package com.radio.xiaomiapp.network

import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Radio Browser API 客户端 —— https://de1.api.radio-browser.info
 *
 * 返回电台列表直接转成 [RadioSource] 实体，source 标记为 RADIOBROWSER。
 * 网络请求均在 IO dispatcher 上进行。
 */
class RadioSourceFetcher(
    private val baseUrl: String = "https://de1.api.radio-browser.info",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val gson: Gson = Gson()
) {

    // ========================== 公共 fetch 接口 ==========================

    suspend fun fetchPopularStations(limit: Int = 100): List<RadioSource> =
        fetchFromRadioBrowser(order = "clickcount", limit = limit)

    suspend fun fetchChineseStations(limit: Int = 100): List<RadioSource> =
        fetchFromRadioBrowser(country = "China", limit = limit)

    suspend fun fetchByTag(tag: String, limit: Int = 100): List<RadioSource> =
        fetchFromRadioBrowser(tag = tag, limit = limit)

    /**
     * 自由组合查询。所有参数可选。
     */
    suspend fun fetchFromRadioBrowser(
        language: String? = null,
        country: String? = null,
        tag: String? = null,
        order: String? = null,
        limit: Int = 100,
        hideBroken: Boolean = true
    ): List<RadioSource> = withContext(Dispatchers.IO) {
        val url = buildString {
            append(baseUrl)
            append("/json/stations/search?")
            if (language != null) append("language=${language.encode()}&")
            if (country != null) append("country=${country.encode()}&")
            if (tag != null) append("tag=${tag.encode()}&")
            if (order != null) append("order=${order.encode()}&")
            append("limit=$limit&")
            append("hidebroken=$hideBroken")
        }

        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string() ?: return@use emptyList()
                val items: List<StationDto> = gson.fromJson(body, LIST_TYPE)
                items.map { it.toRadioSource() }
            }
        }.onFailure { Log.w(TAG, "fetch failed", it) }.getOrDefault(emptyList())
    }

    // ========================== 连通性探测 ==========================

    /** 探测 URL 是否可访问。优先 HEAD，降级 GET。 */
    suspend fun checkConnection(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val head = Request.Builder().url(url).head().build()
            client.newCall(head).execute().use { resp: Response ->
                if (resp.isSuccessful) return@withContext true
            }
            // HEAD 可能不支持，回退 GET 但只读取很小一段
            val get = Request.Builder().url(url).get().build()
            client.newCall(get).execute().use { resp: Response ->
                resp.isSuccessful && resp.body?.let { it.byteStream().read() } != -1
            }
        }.getOrDefault(false)
    }

    // ========================== 数据类 ==========================

    private data class StationDto(
        val name: String?,
        @SerializedName("url_resolved") val urlResolved: String?,
        val url: String?,
        val homepage: String?,
        val favicon: String?,
        val tags: String?,
        val country: String?,
        val language: String?,
        @SerializedName("clickcount") val clickCount: Int = 0,
        val codec: String?,
        val bitrate: Int = 0
    ) {
        fun toRadioSource(): RadioSource {
            val stream = urlResolved?.takeIf { it.isNotBlank() } ?: (url ?: "")
            return RadioSource(
                name = name?.takeIf { it.isNotBlank() } ?: "未知电台",
                streamUrl = stream,
                description = null,
                website = homepage?.takeIf { it.isNotBlank() },
                iconUrl = favicon?.takeIf { it.isNotBlank() },
                category = tags?.split(",")?.firstOrNull()?.trim(),
                language = language?.trim(),
                country = country?.trim(),
                source = RadioSource.SOURCE_RADIOBROWSER,
                connectionStatus = RadioSource.STATUS_UNTESTED
            )
        }
    }

    companion object {
        private const val TAG = "RadioSourceFetcher"
        private const val USER_AGENT = "XiaomiRadio/0.0.1 (+https://github.com)"

        @JvmStatic
        private val LIST_TYPE = com.google.gson.reflect.TypeToken.getParameterized(
            List::class.java,
            StationDto::class.java
        ).type

        private fun String.encode(): String =
            java.net.URLEncoder.encode(this, "UTF-8")
    }
}
