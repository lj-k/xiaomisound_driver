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
import com.radio.xiaomiapp.player.RadioPlayer
import com.radio.xiaomiapp.player.PlaybackMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 播放状态枚举。
 */
enum class PlaybackState { PLAYING, PAUSED, STOPPED, BUFFERING, CONNECTING, ERROR }

/**
 * 播放器页面 ViewModel。
 * 管理当前播放模式、状态、发现设备扫描。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val speakerRepo = RadioApplication.getInstance(app).speakerDeviceRepository

    // ========================== 播放状态 ==========================

    private val _playbackMode = MutableLiveData(PlaybackMode.LOCAL)
    val playbackMode: LiveData<PlaybackMode> = _playbackMode

    private val _playbackState = MutableLiveData(PlaybackState.STOPPED)
    val playbackState: LiveData<PlaybackState> = _playbackState

    private val _currentSource = MutableLiveData<RadioSource?>()
    val currentSource: LiveData<RadioSource?> = _currentSource

    private val _currentSpeaker = MutableLiveData<SpeakerDevice?>()
    val currentSpeaker: LiveData<SpeakerDevice?> = _currentSpeaker

    private val _volume = MutableLiveData(50)
    val volume: LiveData<Int> = _volume

    // ========================== 设备发现 ==========================

    private val _discoveredDevices = MutableStateFlow<List<SpeakerDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<SpeakerDevice>> = _discoveredDevices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var discoveryJob: Job? = null
    private var discoveryManager: DeviceDiscoveryManager? = null

    /** 播放器实例，UI 层可以直接操作以避开 Service 的复杂性。 */
    var radioPlayer: RadioPlayer? = null
        private set

    // ========================== 控制 ==========================

    fun ensurePlayer(): RadioPlayer {
        radioPlayer?.let { return it }
        val ctx = getApplication<Application>().applicationContext
        val p = RadioPlayer(ctx)
        p.setListener(object : RadioPlayer.PlaybackListener {
            override fun onPlay() { _playbackState.postValue(PlaybackState.PLAYING); _playbackMode.postValue(p.playbackMode) }
            override fun onPause() { _playbackState.postValue(PlaybackState.PAUSED) }
            override fun onStop() { _playbackState.postValue(PlaybackState.STOPPED) }
            override fun onBuffering() { _playbackState.postValue(PlaybackState.BUFFERING) }
            override fun onConnecting() { _playbackState.postValue(PlaybackState.CONNECTING) }
            override fun onError(message: String) { _playbackState.postValue(PlaybackState.ERROR) }
        })
        radioPlayer = p
        return p
    }

    fun play(source: RadioSource, speaker: SpeakerDevice?) {
        val p = ensurePlayer()
        _currentSource.value = source
        if (speaker != null) {
            _currentSpeaker.value = speaker
            p.switchToSpeaker(speaker)
        } else {
            _currentSpeaker.value = null
            p.switchToLocal()
        }
        p.playSource(source)
    }

    fun togglePlayPause() {
        val p = radioPlayer ?: return
        if (p.isPlaying) p.pause() else p.resume()
    }

    fun stop() {
        radioPlayer?.stop()
        _currentSource.value = null
    }

    fun switchToLocal() {
        radioPlayer?.switchToLocal()
        _currentSpeaker.value = null
    }

    fun switchToSpeaker(device: SpeakerDevice) {
        radioPlayer?.switchToSpeaker(device)
        _currentSpeaker.value = device
    }

    fun setVolume(v: Int) {
        radioPlayer?.setVolume(v)
        _volume.value = v
    }

    // ========================== 设备扫描 ==========================

    fun scanSpeakers() {
        if (_scanning.value) return
        val ctx = getApplication<Application>().applicationContext
        val manager = DeviceDiscoveryManager(ctx).also { discoveryManager = it }
        _scanning.value = true

        discoveryJob = viewModelScope.launch {
            val seen = mutableSetOf<String>()
            manager.discover().collect { device ->
                // 避免重复
                if (device.ipAddress in seen) return@collect
                seen += device.ipAddress

                // 尝试 MiIO hello 获取 token / deviceId（非必须，但有助于快速识别）
                val placeholder = device.toSpeakerDevice()
                val saved = speakerRepo.upsert(placeholder)

                _discoveredDevices.value = _discoveredDevices.value + saved
            }
        }

        // 15s 后停止扫描
        viewModelScope.launch {
            kotlinx.coroutines.delay(15000L)
            stopScan()
        }
    }

    fun stopScan() {
        _scanning.value = false
        discoveryJob?.cancel()
        discoveryManager?.stopAll()
        discoveryManager = null
    }

    fun saveDiscoveredDevice(device: SpeakerDevice) {
        viewModelScope.launch {
            speakerRepo.upsert(device)
        }
    }

    // ========================== 清理 ==========================

    override fun onCleared() {
        super.onCleared()
        stopScan()
        radioPlayer?.release()
        radioPlayer = null
    }
}
