package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.network.RadioSourceFetcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 电台源页面 ViewModel。
 * 提供：所有源、收藏、分类、搜索、在线抓取。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SourcesViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = RadioApplication.getInstance(app).radioSourceRepository
    private val fetcher = RadioSourceFetcher()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** 搜索结果：空字符串时走全量列表，否则按关键词过滤。 */
    val sources = _query.flatMapLatest { q ->
        if (q.isBlank()) repo.getAllSources() else repo.search(q)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favorites = repo.getFavoriteSources()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val categories = repo.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 当前 fetch 任务是否在运行。 */
    private val _fetching = MutableStateFlow(false)
    val fetching: StateFlow<Boolean> = _fetching.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    // ========================== 用户动作 ==========================

    fun setQuery(q: String) {
        _query.value = q
    }

    fun addSource(source: RadioSource) {
        viewModelScope.launch {
            repo.upsert(source)
        }
    }

    fun deleteSource(source: RadioSource) {
        viewModelScope.launch { repo.delete(source) }
    }

    fun toggleFavorite(source: RadioSource) {
        viewModelScope.launch { repo.toggleFavorite(source.id) }
    }

    fun updateSource(source: RadioSource) {
        viewModelScope.launch { repo.update(source) }
    }

    // ========================== 在线抓取 ==========================

    enum class FetchType { POPULAR, CHINESE, TAG }

    fun fetchOnlineSources(type: FetchType, tag: String? = null) {
        if (_fetching.value) return
        _fetching.value = true
        _lastError.value = null
        viewModelScope.launch {
            runCatching {
                when (type) {
                    FetchType.POPULAR -> fetcher.fetchPopularStations()
                    FetchType.CHINESE -> fetcher.fetchChineseStations()
                    FetchType.TAG -> fetcher.fetchByTag(tag ?: "")
                }
            }.onSuccess { list ->
                if (list.isNotEmpty()) repo.upsertAll(list)
            }.onFailure { _lastError.value = it.message }
            _fetching.value = false
        }
    }

    /** 批量检测连接状态。 */
    fun checkConnections(sources: List<RadioSource>) {
        viewModelScope.launch {
            sources.forEach { src ->
                val ok = fetcher.checkConnection(src.streamUrl)
                repo.updateConnectionStatus(
                    src.id,
                    if (ok) RadioSource.STATUS_CONNECTABLE else RadioSource.STATUS_UNCONNECTABLE
                )
            }
        }
    }
}
