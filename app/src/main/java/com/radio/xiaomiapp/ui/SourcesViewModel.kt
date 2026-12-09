package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.DeviceDiscoveryManager
import com.radio.xiaomiapp.discovery.DiscoveredDevice
import com.radio.xiaomiapp.network.RadioSourceFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 音频源 ViewModel
 * version: 0.0.1
 */
class SourcesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val repository = app.radioSourceRepository
    private val fetcher = RadioSourceFetcher()

    // 数据源
    val allSources = repository.getAllSources()
    val categories = repository.getAllCategories()
    val favoriteSources = repository.getFavoriteSources()

    // UI状态
    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val _checkResults = MutableLiveData<CheckResult>()
    val checkResults: LiveData<CheckResult> = _checkResults

    private var currentFetchJob: Job? = null

    // ===== 数据操作 =====

    fun addSource(source: RadioSource) {
        viewModelScope.launch {
            repository.insert(source.copy(
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            ))
        }
    }

    fun deleteSource(source: RadioSource) {
        viewModelScope.launch {
            repository.delete(source)
        }
    }

    fun toggleFavorite(source: RadioSource) {
        viewModelScope.launch {
            repository.updateFavorite(source.id, !source.isFavorite)
        }
    }

    /**
     * 从网络获取电台
     */
    fun fetchOnlineSources(type: FetchType) {
        currentFetchJob?.cancel()
        currentFetchJob = viewModelScope.launch(Dispatchers.IO) {
            _isLoading.postValue(true)
            _error.postValue(null)

            try {
                val sources = when (type) {
                    FetchType.POPULAR -> fetcher.fetchPopularStations()
                    FetchType.CHINESE -> fetcher.fetchChineseStations()
                    FetchType.SHOUTCAST -> fetcher.fetchFromShoutcast()
                    is FetchType.TAG -> fetcher.fetchByTag(type.tag)
                }

                if (sources.isNotEmpty()) {
                    repository.insertAll(sources)
                }
                _checkResults.postValue(CheckResult(
                    fetchedCount = sources.size,
                    message = "获取到 ${sources.size} 个电台"
                ))
            } catch (e: Exception) {
                _error.postValue(e.message ?: "获取失败")
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    /**
     * 批量检测音频源连接可行性
     */
    fun checkConnections(sources: List<RadioSource>) {
        viewModelScope.launch(Dispatchers.IO) {
            var connectable = 0
            var unconnectable = 0
            var unchecked = 0

            sources.forEach { source ->
                val isConnectable = fetcher.checkConnection(source.streamUrl)
                val status = if (isConnectable) {
                    connectable++
                    RadioSource.STATUS_CONNECTABLE
                } else {
                    unconnectable++
                    RadioSource.STATUS_UNCONNECTABLE
                }

                repository.updateConnectionStatus(source.id, status)
            }

            unchecked = sources.size - connectable - unconnectable
            _checkResults.postValue(CheckResult(
                connectable = connectable,
                unconnectable = unconnectable,
                unchecked = unchecked,
                message = "检测完成"
            ))
        }
    }

    fun clearError() {
        _error.value = null
    }
}

data class CheckResult(
    val fetchedCount: Int = 0,
    val connectable: Int = 0,
    val unconnectable: Int = 0,
    val unchecked: Int = 0,
    val message: String = ""
)

sealed class FetchType {
    data object POPULAR : FetchType()
    data object CHINESE : FetchType()
    data object SHOUTCAST : FetchType()
    data class TAG(val tag: String) : FetchType()
}
