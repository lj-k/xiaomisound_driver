package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.DeviceDiscoveryManager
import com.radio.xiaomiapp.discovery.DiscoveredDevice
import com.radio.xiaomiapp.player.RadioPlayer
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 播放器 ViewModel
 * version: 0.0.1
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val speakerRepository = app.speakerDeviceRepository
    private val sourceRepository = app.radioSourceRepository

    // 播放状态
    private val player = RadioPlayer(application)

    // Flow暴露给Fragment，Fragment用collect
    val onlineDevices = speakerRepository.getOnlineDevices()
    val defaultDevice = speakerRepository.getDefaultDevice()

    // 播放状态 - LiveData暴露
    private val _playbackState = MutableLiveData(PlaybackState.STOPPED)
    val playbackState: LiveData<PlaybackState> = _playbackState

    private val _currentSource = MutableLiveData<RadioSource?>()
    val currentSource: LiveData<RadioSource?> = _currentSource

    private val _currentDevice = MutableLiveData<SpeakerDevice?>()
    val currentDevice: LiveData<SpeakerDevice?> = _currentDevice

    private val _playbackMode = MutableLiveData(RadioPlayer.MODE_LOCAL)
    val playbackMode: LiveData<String> = _playbackMode

    private val _isScanning = MutableLiveData(false)
    val isScanning: LiveData<Boolean> = _isScanning

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val _discoveredDevices = MutableLiveData<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: LiveData<List<DiscoveredDevice>> = _discoveredDevices

    private var discoveryJob: Job? = null

    init {
        player.addListener(object : com.radio.xiaomiapp.player.PlaybackListener {
            override fun onPlay() { _playbackState.postValue(PlaybackState.PLAYING) }
            override fun onPause() { _playbackState.postValue(PlaybackState.PAUSED) }
            override fun onStop() { _playbackState.postValue(PlaybackState.STOPPED) }
            override fun onBuffering() { _playbackState.postValue(PlaybackState.BUFFERING) }
            override fun onConnecting() { _playbackState.postValue(PlaybackState.CONNECTING) }
            override fun onError(message: String) { _error.postValue(message) }
        })
    }

    // ===== 播放控制 =====

    fun play(source: RadioSource, speakerDevice: SpeakerDevice? = null) {
        viewModelScope.launch {
            _currentSource.value = source

            val mode: String
            val actualSpeaker: SpeakerDevice?

            if (speakerDevice != null) {
                actualSpeaker = speakerDevice
                _currentDevice.value = speakerDevice
                mode = RadioPlayer.MODE_SPEAKER
            } else {
                val default = defaultDevice.first()
                if (default != null) {
                    actualSpeaker = default
                    _currentDevice.value = default
                    mode = RadioPlayer.MODE_SPEAKER
                } else {
                    actualSpeaker = null
                    mode = RadioPlayer.MODE_LOCAL
                }
            }
            _playbackMode.value = mode

            player.play(source.streamUrl, mode, actualSpeaker)

            sourceRepository.updateLastPlayed(source.id)
        }
    }

    fun togglePlayPause() {
        when (_playbackState.value) {
            PlaybackState.PLAYING -> player.pause()
            PlaybackState.PAUSED -> player.resume()
            PlaybackState.STOPPED, null -> _currentSource.value?.let { play(it) }
            else -> {}
        }
    }

    fun stop() {
        player.stop()
        _currentSource.value = null
        _currentDevice.value = null
    }

    fun switchToSpeaker(speaker: SpeakerDevice) {
        viewModelScope.launch {
            _currentDevice.value = speaker
            _playbackMode.value = RadioPlayer.MODE_SPEAKER
            _currentSource.value?.let {
                player.switchToSpeaker(speaker)
            }
        }
    }

    fun switchToLocal() {
        _currentDevice.value = null
        _playbackMode.value = RadioPlayer.MODE_LOCAL
        player.switchToLocal()
    }

    fun setVolume(volume: Float) {
        player.setVolume(volume)
    }

    // ===== 设备发现 =====

    fun scanSpeakers() {
        discoveryJob?.cancel()
        _isScanning.value = true

        val manager = DeviceDiscoveryManager(getApplication())
        discoveryJob = viewModelScope.launch(Dispatchers.IO) {
            val found = mutableListOf<DiscoveredDevice>()
            manager.discoverXiaomiSpeakers().collect { device ->
                if (found.none { it.ipAddress == device.ipAddress }) {
                    found.add(device)
                    _discoveredDevices.postValue(found.toList())
                }
            }
        }
    }

    fun stopScan() {
        discoveryJob?.cancel()
        _isScanning.value = false
    }

    fun saveDiscoveredDevice(device: DiscoveredDevice) {
        viewModelScope.launch {
            val existing = speakerRepository.getDeviceByIp(device.ipAddress)
            if (existing == null) {
                speakerRepository.insert(device.toSpeakerDevice())
            } else {
                speakerRepository.updateOnlineStatus(existing.id, true)
            }
        }
    }

    fun addManualDevice(name: String, ip: String, port: Int, token: String, model: String? = null) {
        viewModelScope.launch {
            val device = SpeakerDevice(
                name = name,
                model = model,
                ipAddress = ip,
                port = port,
                token = token,
                discoveredBy = "manual"
            )
            speakerRepository.insert(device)
        }
    }

    fun setDefaultDevice(device: SpeakerDevice) {
        viewModelScope.launch {
            speakerRepository.setDefault(device.id)
        }
    }

    fun deleteDevice(device: SpeakerDevice) {
        viewModelScope.launch {
            speakerRepository.delete(device)
        }
    }

    fun clearError() {
        _error.value = null
    }

    override fun onCleared() {
        super.onCleared()
        player.stop()
    }
}

enum class PlaybackState {
    PLAYING, PAUSED, STOPPED, BUFFERING, CONNECTING, ERROR
}
