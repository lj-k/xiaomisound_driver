package com.radio.xiaomiapp.sources.providers

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.sources.ProviderResult
import com.radio.xiaomiapp.sources.RadioBrowserApi
import com.radio.xiaomiapp.sources.StationDraft
import com.radio.xiaomiapp.sources.StationProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 内置电台源适配器
 * 版本：0.1.0
 */
private val httpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
}

private fun getText(url: String): String {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "XiaomiRadio/0.1.0 (Android; +https://github.com/lj-k/xiaomisound_driver)")
        .build()
    httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
        return response.body?.string() ?: ""
    }
}

/** Radio Browser 官方源 */
class RadioBrowserProvider(
    private val query: RadioBrowserApi.Query = RadioBrowserApi.Query(countryCode = "CN", limit = 300)
) : StationProvider {
    override val id = "radio_browser"
    override val displayName = "Radio Browser"
    override val description = "全球开源电台数据库，按热度获取"

    override suspend fun fetch(): ProviderResult = runCatching {
        val api = RadioBrowserApi()
        val list = api.search(query)
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未获取到电台" else "获取 ${list.size} 个电台")
    }.getOrElse {
        AppLog.e("RadioBrowserProvider", "获取失败", it)
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** wangroyal.github.io/radio：Radio Browser 前端，按中文热门同步 */
class WangRoyalProvider : StationProvider {
    override val id = "wangroyal"
    override val displayName = "华语电台（WangRoyal）"
    override val description = "参考 wangroyal.github.io/radio 的华语热门电台"

    override suspend fun fetch(): ProviderResult = runCatching {
        val api = RadioBrowserApi()
        val list = api.search(
            RadioBrowserApi.Query(countryCode = "CN", language = "chinese", limit = 300)
        ).map { it.copy(provider = id) }
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未获取到电台" else "获取 ${list.size} 个华语电台")
    }.getOrElse {
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** pudone.com/zh/online-radio：Radio Browser 前端，按全球热门同步 */
class PudoneProvider : StationProvider {
    override val id = "pudone"
    override val displayName = "全球热门（Pudone）"
    override val description = "参考 pudone.com 的全球热门电台"

    override suspend fun fetch(): ProviderResult = runCatching {
        val api = RadioBrowserApi()
        val list = api.search(RadioBrowserApi.Query(limit = 300)).map { it.copy(provider = id) }
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未获取到电台" else "获取 ${list.size} 个全球热门电台")
    }.getOrElse {
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** radiobunny.cn 快照 */
class RadioBunnyProvider : StationProvider {
    override val id = "radiobunny"
    override val displayName = "RadioBunny"
    override val description = "radiobunny.cn 公开快照（约 2000+ 电台）"

    override suspend fun fetch(): ProviderResult = runCatching {
        val json = getText("https://radiobunny.cn/stations-snapshot.json")
        val stations = JSONObject(json).optJSONArray("stations") ?: JSONArray()
        val list = RadioBrowserApi().parseStations(stations, id)
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "快照为空" else "获取 ${list.size} 个电台")
    }.getOrElse {
        AppLog.e("RadioBunnyProvider", "获取失败", it)
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** fm365.space 静态中国电台数据 */
class Fm365Provider : StationProvider {
    override val id = "fm365"
    override val displayName = "FM365 中国电台"
    override val description = "fm365.space 静态中国电台列表"

    override suspend fun fetch(): ProviderResult = runCatching {
        val json = getText("https://fm365.space/static/china-stations.json")
        val root = JSONArray(json)
        val list = mutableListOf<StationDraft>()
        for (c in 0 until root.length()) {
            val country = root.optJSONObject(c) ?: continue
            val countryName = country.optString("country").ifBlank { "中国" }
            val provinces = country.optJSONArray("provinces") ?: JSONArray()
            for (p in 0 until provinces.length()) {
                val province = provinces.optJSONObject(p) ?: continue
                val provinceName = province.optString("name")
                val radios = province.optJSONArray("radios") ?: JSONArray()
                for (r in 0 until radios.length()) {
                    val radio = radios.optJSONObject(r) ?: continue
                    val urls = radio.optJSONArray("urls") ?: JSONArray()
                    val url = (0 until urls.length()).map { urls.optString(it) }
                        .firstOrNull { it.startsWith("http") } ?: continue
                    val name = radio.optString("name").ifBlank { "未命名电台" }
                    list += StationDraft(
                        name = name,
                        streamUrl = url,
                        country = countryName,
                        language = "chinese",
                        genre = provinceName,
                        tags = radio.optString("frequency").takeIf { it.isNotBlank() },
                        logoUrl = radio.optString("icon").takeIf { it.isNotBlank() },
                        provider = id,
                        streamFormat = if (url.contains(".m3u8", true)) "HLS" else "MP3"
                    )
                }
            }
        }
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未解析到电台" else "获取 ${list.size} 个电台")
    }.getOrElse {
        AppLog.e("Fm365Provider", "获取失败", it)
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/**
 * aifm.net.cn：页面本身不暴露结构化数据，且 /api/ 被 robots 禁止抓取。
 * 为保证可用性，回退到 Radio Browser 中文热门（明确标注来源）。
 */
class AifmProvider : StationProvider {
    override val id = "aifm"
    override val displayName = "AiFM 中文电台"
    override val description = "aifm.net.cn（公开页面无结构化数据，回退 Radio Browser 中文源）"

    override suspend fun fetch(): ProviderResult = runCatching {
        // 先尝试读取公开页面，若未来页面内嵌数据则解析
        val html = runCatching { getText("https://aifm.net.cn/free-online-radio.html") }.getOrDefault("")
        val embedded = parseEmbedded(html)
        if (embedded.isNotEmpty()) {
            return ProviderResult(id, displayName, embedded, true, "从页面解析 ${embedded.size} 个电台")
        }

        val list = RadioBrowserApi().search(
            RadioBrowserApi.Query(countryCode = "CN", language = "chinese", limit = 300)
        ).map { it.copy(provider = "radio_browser") }
        ProviderResult(
            id, displayName, list, success = false,
            message = "aifm 未提供可解析的公开数据（/api 受 robots 限制），本条回退 Radio Browser 中文源 ${list.size} 条，不计入 aifm 验收"
        )
    }.getOrElse {
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }

    private fun parseEmbedded(html: String): List<StationDraft> {
        val match = Regex("window\\.__INITIAL_STATE__\\s*=\\s*(\\{.*?\\});", RegexOption.DOT_MATCHES_ALL)
            .find(html) ?: return emptyList()
        return runCatching {
            val json = JSONObject(match.groupValues[1])
            val arr = json.optJSONArray("stations") ?: return emptyList()
            RadioBrowserApi().parseStations(arr, id)
        }.getOrDefault(emptyList())
    }
}
