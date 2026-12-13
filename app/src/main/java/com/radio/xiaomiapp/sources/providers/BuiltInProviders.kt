package com.radio.xiaomiapp.sources.providers

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.sources.ProviderResult
import com.radio.xiaomiapp.sources.RadioBrowserApi
import com.radio.xiaomiapp.sources.StationDraft
import com.radio.xiaomiapp.sources.StationProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 内置电台源适配器
 * 版本：0.3.0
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

/** Radio Browser 官方源（中文） */
class RadioBrowserProvider(
    private val query: RadioBrowserApi.Query = RadioBrowserApi.Query(countryCode = "CN", limit = 500)
) : StationProvider {
    override val id = "radio_browser"
    override val displayName = "Radio Browser 中文"
    override val description = "Radio Browser 中文电台，按热度获取"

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

/** Radio Browser 全球/多语言/多风格聚合 */
class RadioBrowserGlobalProvider : StationProvider {
    override val id = "radio_browser_global"
    override val displayName = "Radio Browser 全球"
    override val description = "全球热门 + 多语言 + 新闻/音乐/爵士/古典/摇滚/流行/谈话"

    override suspend fun fetch(): ProviderResult = runCatching {
        val queries = listOf(
            RadioBrowserApi.Query(limit = 600),
            RadioBrowserApi.Query(language = "english", limit = 200),
            RadioBrowserApi.Query(language = "spanish", limit = 120),
            RadioBrowserApi.Query(language = "japanese", limit = 80),
            RadioBrowserApi.Query(language = "korean", limit = 80),
            RadioBrowserApi.Query(language = "french", limit = 80),
            RadioBrowserApi.Query(language = "german", limit = 80),
            RadioBrowserApi.Query(language = "cantonese", limit = 60),
            RadioBrowserApi.Query(language = "russian", limit = 60),
            RadioBrowserApi.Query(language = "portuguese", limit = 60),
            RadioBrowserApi.Query(language = "arabic", limit = 60),
            RadioBrowserApi.Query(language = "hindi", limit = 60),
            RadioBrowserApi.Query(tag = "news", limit = 150),
            RadioBrowserApi.Query(tag = "music", limit = 150)
        )
        val api = RadioBrowserApi()
        val all = mutableListOf<StationDraft>()
        kotlinx.coroutines.coroutineScope {
            val semaphore = kotlinx.coroutines.sync.Semaphore(4)
            queries.forEach { q ->
                launch {
                    semaphore.withPermit {
                        val list = api.search(q)
                        synchronized(all) { all += list }
                    }
                }
            }
        }
        val list = all.distinctBy { it.streamUrl }.take(2000).map { it.copy(provider = id) }
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未获取到电台" else "获取 ${list.size} 个全球/多语言电台")
    }.getOrElse {
        AppLog.e("RadioBrowserGlobalProvider", "获取失败", it)
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** Icecast 公开目录（dir.xiph.org yp.xml） */
class IcecastProvider : StationProvider {
    override val id = "icecast"
    override val displayName = "Icecast 目录"
    override val description = "dir.xiph.org 公开 Icecast 电台目录"

    override suspend fun fetch(): ProviderResult = runCatching {
        // YP 目录是持续输出的大文件：流式读取，达到上限或超时即停止
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("https://dir.xiph.org/yp.xml")
            .header("User-Agent", "XiaomiRadio/0.1.1")
            .build()
        val list = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val stream = response.body?.byteStream() ?: return@use emptyList()
            com.radio.xiaomiapp.sources.DirectoryParsers.parseIcecastStream(stream, id, limit = 300)
        }
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "目录为空" else "流式获取 ${list.size} 个电台")
    }.getOrElse {
        AppLog.e("IcecastProvider", "获取失败", it)
        ProviderResult(id, displayName, success = false, message = it.message ?: "获取失败")
    }
}

/** SomaFM 精选频道 */
class SomaFmProvider : StationProvider {
    override val id = "somafm"
    override val displayName = "SomaFM"
    override val description = "SomaFM 51 个精选音乐频道（英语）"

    override suspend fun fetch(): ProviderResult = runCatching {
        val json = getText("https://somafm.com/channels.json")
        val list = com.radio.xiaomiapp.sources.DirectoryParsers.parseSomaFm(json, id)
        ProviderResult(id, displayName, list, success = list.isNotEmpty(),
            message = if (list.isEmpty()) "未解析到频道" else "获取 ${list.size} 个频道")
    }.getOrElse {
        AppLog.e("SomaFmProvider", "获取失败", it)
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

/** Radio Paradise：听众赞助、人工选曲的常驻频道 */
class RadioParadiseProvider : StationProvider {
    override val id = "radioparadise"
    override val displayName = "Radio Paradise"
    override val description = "6 个常驻频道：Main/Mellow/Rock/Global/Beyond/Radio 2050"

    override suspend fun fetch(): ProviderResult {
        val website = "https://radioparadise.com/"
        val list = listOf(
            channel("Radio Paradise Main Mix", "aac-320", "eclectic", "成人另类与折衷音乐主频道"),
            channel("Radio Paradise Mellow Mix", "mellow-320", "chillout", "舒缓、氛围与深夜音乐"),
            channel("Radio Paradise Rock Mix", "rock-320", "rock", "经典摇滚与现代摇滚"),
            channel("Radio Paradise Global Mix", "global-320", "world", "世界各地民族与融合音乐"),
            channel("Radio Paradise Beyond", "beyond-320", "alternative", "边界更宽的另类与实验选曲"),
            channel("Radio Paradise Radio 2050", "radio2050-320", "eclectic", "面向未来的跨年代混编")
        ).map { it.copy(website = website) }
        return ProviderResult(id, displayName, list, true, "获取 ${list.size} 个精选频道")
    }

    private fun channel(name: String, mount: String, genre: String, intro: String) = StationDraft(
        name = name,
        streamUrl = "https://stream.radioparadise.com/$mount",
        country = "美国",
        language = "english",
        genre = genre,
        website = "https://radioparadise.com/",
        description = "由 Bill Goldsmith 夫妇于 2000 年创办的听众赞助网络电台，以无算法人工选曲闻名；$intro。",
        provider = id,
        streamFormat = "AAC",
        bitrate = 320,
        codec = "AAC"
    )
}

/** OnlyHit：面向车载与移动端的免费 MP3 流行音乐频道 */
class OnlyHitProvider : StationProvider {
    override val id = "onlyhit"
    override val displayName = "OnlyHit"
    override val description = "5 个 MP3 频道：OnlyHit/Gold/Japan/K-Pop/Top Hits"

    override suspend fun fetch(): ProviderResult {
        val website = "https://api.onlyhit.us/"
        val list = listOf(
            onlyHit("OnlyHit", "onlyhits", "english", "pop", "主流流行与舞曲"),
            onlyHit("OnlyHit Gold", "gold", "english", "oldies", "经典金曲与怀旧流行"),
            onlyHit("OnlyHit Japan", "japan", "japanese", "pop", "日本流行与动漫音乐"),
            onlyHit("OnlyHit K-Pop", "kpop", "korean", "pop", "韩国流行与偶像团体"),
            onlyHit("Top Hits", "tophits", "english", "pop", "当下热门榜单")
        ).map { it.copy(website = website) }
        return ProviderResult(id, displayName, list, true, "获取 ${list.size} 个频道")
    }

    private fun onlyHit(
        name: String,
        mount: String,
        language: String,
        genre: String,
        intro: String
    ) = StationDraft(
        name = name,
        streamUrl = "https://cdn.onlyhitsradio.net/$mount",
        language = language,
        genre = genre,
        website = "https://api.onlyhit.us/",
        description = "OnlyHit 是面向 CarPlay、Android Auto 与移动端的免费 MP3 电台网络，提供稳定 CDN 直播；本频道主打$intro。",
        provider = id,
        streamFormat = "MP3",
        codec = "MP3"
    )
}

/** Radio Swiss：SRG SSR 旗下公共音乐电台 */
class SwissRadioProvider : StationProvider {
    override val id = "swissradio"
    override val displayName = "Radio Swiss"
    override val description = "瑞士公共音乐电台：Jazz/Pop/Classic"

    override suspend fun fetch(): ProviderResult {
        val list = listOf(
            swiss("Radio Swiss Jazz", "rsj", "jazz", "爵士、蓝调与灵魂乐", "https://www.radioswissjazz.ch/"),
            swiss("Radio Swiss Pop", "rsp", "pop", "瑞士与欧美流行金曲", "https://www.radioswisspop.ch/"),
            swiss("Radio Swiss Classic", "rsc_de", "classical", "古典音乐与室内乐", "https://www.radioswissclassic.ch/")
        )
        return ProviderResult(id, displayName, list, true, "获取 ${list.size} 个频道")
    }

    private fun swiss(
        name: String,
        mount: String,
        genre: String,
        intro: String,
        website: String
    ) = StationDraft(
        name = name,
        streamUrl = "https://stream.srg-ssr.ch/m/$mount/mp3_128",
        country = "瑞士",
        language = "german, english, french",
        genre = genre,
        website = website,
        description = "瑞士广播公司 SRG SSR 旗下的公共音乐电台，全天播出$intro，广告极少。",
        provider = id,
        streamFormat = "MP3",
        bitrate = 128,
        codec = "MP3"
    )
}

