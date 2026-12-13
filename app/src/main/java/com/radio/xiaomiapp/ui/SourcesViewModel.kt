package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.config.UpdateGate
import com.radio.xiaomiapp.core.export.DatabaseExporter
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.StationFacets
import com.radio.xiaomiapp.core.util.StationFilter
import com.radio.xiaomiapp.core.util.StationFilterEngine
import com.radio.xiaomiapp.core.util.TestConcurrency
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.sources.PlaylistParser
import com.radio.xiaomiapp.sources.ProviderResult
import com.radio.xiaomiapp.sources.RadioBrowserApi
import com.radio.xiaomiapp.sources.StationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 电台源 ViewModel
 * 版本：0.3.0
 */
class SourcesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val repository = app.stationRepository
    private val registry = app.providerRegistry

    val allStations: StateFlow<List<RadioStation>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val countries: StateFlow<List<String>> = repository.observeCountries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val languages: StateFlow<List<String>> = repository.observeLanguages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val genres: StateFlow<List<String>> = repository.observeGenres()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val providers: StateFlow<List<String>> = repository.observeProviders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _filter = MutableStateFlow(StationFilter())
    val filter: StateFlow<StationFilter> = _filter.asStateFlow()

    /**
     * 列表与五维分面一次计算，并放到 Default 线程：
     * 4481 条数据时避免主线程重复拆分标签造成卡顿与计数滞后。
     */
    val computation: StateFlow<StationFilterEngine.Computation> =
        combine(allStations, _filter) { list, filter -> StationFilterEngine.compute(list, filter) }
            .flowOn(Dispatchers.Default)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                StationFilterEngine.Computation(
                    emptyList(),
                    StationFacets.buildStats(emptyList(), StationFilter())
                )
            )

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _progressText = MutableStateFlow("")
    val progressText: StateFlow<String> = _progressText.asStateFlow()

    private val _checkProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val checkProgress: StateFlow<Pair<Int, Int>?> = _checkProgress.asStateFlow()

    fun setFilter(filter: StationFilter) {
        _filter.value = filter
    }

    fun clearFilter() {
        _filter.value = StationFilter()
    }

    fun setQuery(query: String) {
        _filter.value = _filter.value.copy(query = query)
    }

    fun consumeMessage() {
        _message.value = null
    }

    // ============ 手动添加 ============

    fun addManual(
        url: String,
        name: String,
        genre: String,
        country: String,
        language: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            onResult(false, "请输入有效的 http(s) 音频流地址")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var finalUrl = trimmed
                var finalName = name.trim()
                if (PlaylistParser.isPlaylistUrl(trimmed)) {
                    val playable = PlaylistParser.resolvePlayableUrl(trimmed)
                    if (playable != trimmed) finalUrl = playable
                    if (finalName.isBlank()) {
                        val content = fetchPlaylist(trimmed)
                        val entry = content?.let { PlaylistParser.parse(it, trimmed).firstOrNull() }
                        if (entry?.name != null) finalName = entry.name!!
                    }
                }
                if (finalName.isBlank()) {
                    finalName = runCatching { java.net.URL(finalUrl).host }.getOrDefault("手动电台")
                }
                val existing = repository.findByUrl(finalUrl)
                if (existing != null) {
                    withContext(Dispatchers.Main) {
                        onResult(false, "该电台已存在：${existing.name}")
                    }
                    return@launch
                }
                val id = repository.addManual(
                    RadioStation(
                        name = finalName,
                        streamUrl = finalUrl,
                        category = genre.trim().ifBlank { null },
                        country = country.trim().ifBlank { null },
                        language = language.trim().ifBlank { null },
                        source = RadioStation.SOURCE_MANUAL
                    )
                )
                AppLog.i("SourcesViewModel", "手动添加电台 id=$id name=$finalName url=$finalUrl")
                withContext(Dispatchers.Main) { onResult(true, "已添加：$finalName") }
            } catch (e: Exception) {
                AppLog.e("SourcesViewModel", "手动添加失败", e)
                withContext(Dispatchers.Main) { onResult(false, e.message ?: "添加失败") }
            }
        }
    }

    private fun fetchPlaylist(url: String): String? = runCatching {
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        client.newCall(Request.Builder().url(url).header("User-Agent", "XiaomiRadio/0.1.0").build())
            .execute().use { it.body?.string() }
    }.getOrNull()

    // ============ 在线获取 ============

    fun fetchOnline(kind: FetchKind) {
        if (_busy.value) {
            _message.value = "正在更新中，请稍候"
            return
        }
        if (!UpdateGate.tryAcquire()) {
            _message.value = "已有更新任务在运行，请稍候"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _busy.value = true
            try {
                val api = RadioBrowserApi()
                val query = when (kind) {
                    FetchKind.CHINESE_HOT -> RadioBrowserApi.Query(countryCode = "CN", limit = 500)
                    FetchKind.GLOBAL_HOT -> RadioBrowserApi.Query(limit = 800)
                    FetchKind.NEWS -> RadioBrowserApi.Query(tag = "news", limit = 300)
                    FetchKind.MUSIC -> RadioBrowserApi.Query(tag = "music", limit = 500)
                }
                _progressText.value = "正在拉取：${kind.name}"
                val drafts = api.search(query)
                val result = repository.importDrafts(drafts)
                val text = if (drafts.isEmpty()) "获取失败，请检查网络"
                else "新增 ${result.inserted} 个，跳过重复 ${result.skipped} 个"
                _message.value = text
                _progressText.value = ""
                AppLog.i("SourcesViewModel", "在线获取完成 $text")
            } catch (e: Exception) {
                AppLog.e("SourcesViewModel", "在线获取失败", e)
                _message.value = "获取失败：${e.message}"
                _progressText.value = ""
            } finally {
                _busy.value = false
                UpdateGate.release()
            }
        }
    }

    enum class FetchKind { CHINESE_HOT, GLOBAL_HOT, NEWS, MUSIC }

    /** 导出音频源、标签与连通性结果为 SQLite 数据库 */
    fun exportDatabase(onDone: (String?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val stations = runCatching { repository.getAll() }.getOrDefault(emptyList())
            val result = DatabaseExporter.export(
                getApplication<android.app.Application>(),
                stations,
                com.radio.xiaomiapp.BuildConfig.VERSION_NAME
            )
            withContext(Dispatchers.Main) { onDone(result.path) }
        }
    }

    // ============ 站点更新 ============

    fun updateSites(providerIds: List<String>, onDone: (String) -> Unit) {
        if (_busy.value) {
            _message.value = "正在更新中，请稍候"
            return
        }
        if (!UpdateGate.tryAcquire()) {
            _message.value = "已有更新任务在运行，请稍候"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _busy.value = true
            val details = mutableListOf<String>()
            var totalInserted = 0
            try {
                val targets = if (providerIds.isEmpty()) registry.providers
                else registry.providers.filter { it.id in providerIds }
                targets.forEachIndexed { index, provider ->
                    _progressText.value = "更新中 ${index + 1}/${targets.size}：${provider.displayName}"
                    val result: ProviderResult = try {
                        provider.fetch()
                    } catch (e: Exception) {
                        AppLog.e("SourcesViewModel", "站点 ${provider.id} 更新失败", e)
                        ProviderResult(provider.id, provider.displayName, success = false, message = e.message)
                    }
                    val imported = if (result.stations.isNotEmpty()) {
                        repository.importDrafts(result.stations)
                    } else null
                    totalInserted += imported?.inserted ?: 0
                    val detail = buildString {
                        append(result.message ?: if (result.success) "成功" else "失败")
                        if (imported != null) append("，新增 ${imported.inserted}")
                    }
                    details += "${provider.displayName}：$detail"
                    AppLog.i("SourcesViewModel", "站点 ${provider.id}: $detail")
                }
            } finally {
                _busy.value = false
                _progressText.value = ""
                UpdateGate.release()
                val summary = "站点更新完成：新增 $totalInserted 个电台\n\n" + details.joinToString("\n")
                withContext(Dispatchers.Main) { onDone(summary) }
            }
        }
    }

    // ============ 批量检测 ============

    fun checkAll(stations: List<RadioStation>) {
        if (stations.isEmpty()) {
            _message.value = "没有可检测的电台"
            return
        }
        if (_checkProgress.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val permits = TestConcurrency.permitCount(
                taskCount = stations.size,
                cores = Runtime.getRuntime().availableProcessors(),
                totalMemoryMb = totalMemoryMb()
            )
            val semaphore = Semaphore(permits)
            AppLog.i("SourcesViewModel", "批量检测并发度=$permits，电台=${stations.size}")
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val okIds = java.util.Collections.synchronizedList(mutableListOf<Long>())
            val failIds = java.util.Collections.synchronizedList(mutableListOf<Long>())
            var done = 0
            val total = stations.size
            // 批量置为检测中：一次写库、一次 UI 刷新
            repository.setConnectionStatusBatch(stations.map { it.id }, RadioStation.STATUS_DETECTING)
            _checkProgress.value = 0 to total
            kotlinx.coroutines.coroutineScope {
                stations.forEach { station ->
                    launch {
                        semaphore.withPermit {
                            val ok = checkUrl(client, station.streamUrl)
                            if (ok) okIds.add(station.id) else failIds.add(station.id)
                            synchronized(this@SourcesViewModel) {
                                done++
                                // 节流进度回调，避免数千次主线程刷新
                                if (done % permits == 0 || done == total) {
                                    _checkProgress.value = done to total
                                }
                            }
                        }
                    }
                }
            }
            // 结果分组批量落库：两次写库而不是 4481 次
            repository.setConnectionStatusBatch(okIds.toList(), RadioStation.STATUS_CONNECTABLE)
            repository.setConnectionStatusBatch(failIds.toList(), RadioStation.STATUS_UNCONNECTABLE)
            _checkProgress.value = null
            _message.value = "检测完成：可连接 ${okIds.size}，无法连接 ${failIds.size}"
            AppLog.i("SourcesViewModel", "批量检测完成：${okIds.size}/${failIds.size}")
        }
    }

    fun checkOne(station: RadioStation) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setConnectionStatus(station.id, RadioStation.STATUS_DETECTING)
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val ok = checkUrl(client, station.streamUrl)
            repository.setConnectionStatus(
                station.id,
                if (ok) RadioStation.STATUS_CONNECTABLE else RadioStation.STATUS_UNCONNECTABLE
            )
            _message.value = if (ok) "${station.name} 可连接" else "${station.name} 无法连接"
        }
    }

    /** 整机内存（MB），用于决定批量检测并发度 */
    private fun totalMemoryMb(): Int {
        val manager = getApplication<Application>().getSystemService(android.content.Context.ACTIVITY_SERVICE)
            as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return (info.totalMem / (1024 * 1024)).toInt()
    }

    private fun checkUrl(client: OkHttpClient, url: String): Boolean {
        return try {
            val request = Request.Builder().url(url).header("User-Agent", "XiaomiRadio/0.1.0").head().build()
            client.newCall(request).execute().use { response ->
                response.isSuccessful || response.code in listOf(200, 204, 206, 301, 302, 304)
            }
        } catch (e: Exception) {
            try {
                val request = Request.Builder().url(url).header("User-Agent", "XiaomiRadio/0.1.0")
                    .header("Range", "bytes=0-0").build()
                client.newCall(request).execute().use { response ->
                    response.isSuccessful || response.code == 206
                }
            } catch (e2: Exception) {
                false
            }
        }
    }

    // ============ 数据操作 ============

    fun toggleFavorite(station: RadioStation) {
        viewModelScope.launch(Dispatchers.IO) { repository.toggleFavorite(station) }
    }

    fun delete(station: RadioStation) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.delete(station)
            AppLog.i("SourcesViewModel", "删除电台 ${station.name}")
            _message.value = "已删除 ${station.name}"
        }
    }

    fun stationsForProviderSelection(): List<StationProvider> = registry.providers
}
