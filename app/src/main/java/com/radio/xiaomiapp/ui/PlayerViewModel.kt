package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.casting.BluetoothCastController
import com.radio.xiaomiapp.casting.CastDevice
import com.radio.xiaomiapp.casting.CastDiscovery
import com.radio.xiaomiapp.casting.SystemMiPlayController
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.core.program.ProgramGuideFetcher
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.SpeakerDiscovery
import com.radio.xiaomiapp.player.OutputSelectionRules
import com.radio.xiaomiapp.player.OutputSelectionStore
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.player.PlaybackSessionStore
import com.radio.xiaomiapp.player.PlayerStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放器 ViewModel
 * 版本：0.3.1
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val speakerRepository = app.speakerRepository
    private val stationRepository = app.stationRepository

    val state: StateFlow<PlayerStateHolder.State> = PlayerStateHolder.state

    /** 现场输出选择：播放页与输出页共用同一数据源，改一处两处同步 */
    val selection: StateFlow<List<OutputTarget>> = OutputSelectionStore.selection
    val devices: StateFlow<List<SpeakerDevice>> = speakerRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val defaultDevice: StateFlow<SpeakerDevice?> = speakerRepository.observeDefault()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _discovered = MutableStateFlow<List<SpeakerDiscovery.DiscoveredSpeaker>>(emptyList())
    val discovered: StateFlow<List<SpeakerDiscovery.DiscoveredSpeaker>> = _discovered.asStateFlow()

    private val _castDevices = MutableStateFlow<List<CastDevice>>(CastDiscovery.virtualDevices())
    val castDevices: StateFlow<List<CastDevice>> = _castDevices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var scanJob: Job? = null
    private var discovery: SpeakerDiscovery? = null

    private val _station = MutableStateFlow<RadioStation?>(null)
    val station: StateFlow<RadioStation?> = _station.asStateFlow()

    private val _programGuide = MutableStateFlow<ProgramGuideFetcher.Guide?>(null)
    val programGuide: StateFlow<ProgramGuideFetcher.Guide?> = _programGuide.asStateFlow()

    private val _guideLoading = MutableStateFlow(false)
    val guideLoading: StateFlow<Boolean> = _guideLoading.asStateFlow()

    private val _guideError = MutableStateFlow<String?>(null)
    val guideError: StateFlow<String?> = _guideError.asStateFlow()

    private var guideFetchJob: Job? = null
    private var guideRefreshJob: Job? = null
    private var guideFetchToken = 0

    init {
        OutputSelectionStore.ensureLoaded(app)
        // 跟随当前播放电台加载完整信息（介绍、节目单地址）
        viewModelScope.launch {
            state.map { it.stationId }.distinctUntilChanged().collectLatest { stationId ->
                _station.value = if (stationId > 0) {
                    withContext(Dispatchers.IO) { stationRepository.getById(stationId) }
                } else {
                    null
                }
                _programGuide.value = null
                _guideError.value = null
                _guideLoading.value = false
                guideFetchToken++
                guideFetchJob?.cancel()
                if (_station.value != null) refreshProgramGuide()
            }
        }
        // 播放/缓冲期间每 10 分钟自动刷新节目单，暂停/停止后停止刷新
        viewModelScope.launch {
            state.map { it.status }.distinctUntilChanged().collectLatest { status ->
                val active = status == PlayerStateHolder.Status.PLAYING ||
                    status == PlayerStateHolder.Status.BUFFERING
                if (active) startGuideAutoRefresh() else stopGuideAutoRefresh()
            }
        }
    }

    fun refreshProgramGuide() {
        val current = _station.value ?: return
        val url = listOfNotNull(current.programUrl, current.website)
            .firstOrNull { it.startsWith("http", true) }
        if (url == null) {
            guideFetchToken++
            guideFetchJob?.cancel()
            _guideLoading.value = false
            _guideError.value = "该电台未提供节目单地址"
            _programGuide.value = null
            return
        }
        guideFetchJob?.cancel()
        val token = ++guideFetchToken
        val stationId = current.id
        guideFetchJob = viewModelScope.launch {
            _guideLoading.value = true
            try {
                val result = ProgramGuideFetcher.fetch(url)
                if (token == guideFetchToken && _station.value?.id == stationId) {
                    result.onSuccess { _programGuide.value = it }
                        .onFailure { _guideError.value = "节目单获取失败：${it.message ?: "网络错误"}" }
                }
            } finally {
                if (token == guideFetchToken) _guideLoading.value = false
            }
        }
    }

    private fun startGuideAutoRefresh() {
        if (guideRefreshJob?.isActive == true) return
        guideRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(10 * 60 * 1000L)
                refreshProgramGuide()
            }
        }
    }

    private fun stopGuideAutoRefresh() {
        guideRefreshJob?.cancel()
        guideRefreshJob = null
    }

    fun play(station: RadioStation, outputs: List<OutputTarget>) {
        PlaybackService.play(getApplication(), station.id, outputs)
    }

    fun play(station: RadioStation, deviceId: Long?) {
        play(station, OutputTarget.single(deviceId))
    }

    fun replay(stationId: Long, outputs: List<OutputTarget>, volume: Int) {
        PlaybackService.play(getApplication(), stationId, outputs, volume)
    }

    fun replay(stationId: Long, deviceId: Long?, volume: Int) {
        replay(stationId, OutputTarget.single(deviceId), volume)
    }

    fun playWithDefaultDevice(station: RadioStation) {
        viewModelScope.launch {
            val device = withContext(Dispatchers.IO) { speakerRepository.getDefault() }
            PlaybackService.play(getApplication(), station.id, OutputTarget.single(device?.id))
        }
    }

    fun toggle() = PlaybackService.toggle(getApplication())
    fun pause() = PlaybackService.pause(getApplication())
    fun resume() = PlaybackService.resume(getApplication())
    fun stop() = PlaybackService.stop(getApplication())

    fun setVolume(volume: Int) {
        PlaybackService.setVolume(getApplication(), volume)
    }

    /** 应用多输出设备（含声道）：写入现场选择；播放中立即按新矩阵重启当前电台 */
    fun applyOutputs(outputs: List<OutputTarget>) {
        if (outputs.isEmpty()) {
            _message.value = "请至少选择一个输出设备"
            return
        }
        val normalized = OutputSelectionStore.set(getApplication(), outputs)
        val current = PlayerStateHolder.state.value
        val playing = current.stationId > 0 && OutputSelectionRules.isActive(current.status)
        if (playing) {
            PlaybackService.play(getApplication(), current.stationId, normalized, current.volume)
            _message.value = "已切换 ${normalized.size} 个输出设备"
            return
        }
        // 未播放时也把选择同步进播放状态，保证播放页与输出页显示同一份数据
        viewModelScope.launch {
            val states = withContext(Dispatchers.IO) { resolveOutputStates(normalized) }
            PlayerStateHolder.update { state ->
                state.copy(
                    outputs = states,
                    deviceId = states.firstOrNull { it.deviceId > 0 }?.deviceId ?: -1L,
                    deviceName = states.joinToString(" + ") { it.deviceName },
                    mode = resolveMode(states)
                )
            }
            PlaybackSessionStore.updateOutputs(getApplication(), normalized, current.volume)
            _message.value = "已选择 ${normalized.size} 个输出设备"
        }
    }

    /** 把输出目标解析为界面展示用的状态（补齐设备名与投放模式） */
    private suspend fun resolveOutputStates(
        targets: List<OutputTarget>
    ): List<PlayerStateHolder.OutputState> = targets.map { target ->
        val deviceId = target.deviceId
        if (deviceId == null) {
            PlayerStateHolder.OutputState(
                -1L,
                target.localRoute.label,
                PlayerStateHolder.Mode.LOCAL,
                target.channels,
                target.localRoute
            )
        } else {
            val device = speakerRepository.getById(deviceId)
            PlayerStateHolder.OutputState(
                device?.id ?: deviceId,
                device?.name ?: "设备#$deviceId",
                if (device?.supportsMiPlay == true) PlayerStateHolder.Mode.MIPLAY
                else PlayerStateHolder.Mode.SPEAKER,
                target.channels,
                target.localRoute
            )
        }
    }

    private fun resolveMode(states: List<PlayerStateHolder.OutputState>): PlayerStateHolder.Mode {
        val modes = states.map { it.mode }.distinct()
        return when {
            modes.isEmpty() -> PlayerStateHolder.Mode.LOCAL
            modes.size == 1 -> modes.first()
            else -> PlayerStateHolder.Mode.MULTI
        }
    }

    fun setDefaultDevice(device: SpeakerDevice) {
        viewModelScope.launch(Dispatchers.IO) { speakerRepository.setDefault(device) }
    }

    fun updateDeviceNote(device: SpeakerDevice, note: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            speakerRepository.updateNote(device, note)
            _message.value = "备注已保存：${device.name}"
        }
    }

    /**
     * 打开系统小米妙播设备选择器。
     * 官方 SDK 需要开发者平台权限；未授权时返回 NoPermission。
     */
    fun openMiPlayPicker(): SystemMiPlayController.Result =
        SystemMiPlayController.open(getApplication())

    fun openBluetoothSettings(): Boolean =
        BluetoothCastController.openSettings(getApplication())

    fun deleteDevice(device: SpeakerDevice) {
        viewModelScope.launch(Dispatchers.IO) {
            speakerRepository.delete(device)
            _message.value = "已删除设备 ${device.name}"
        }
    }

    fun saveDiscovered(device: SpeakerDiscovery.DiscoveredSpeaker, note: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = speakerRepository.saveDiscovered(device)
            if (!note.isNullOrBlank()) speakerRepository.updateNote(saved, note)
            AppLog.i(
                "PlayerViewModel",
                "保存扫描设备 ${device.name}@${device.ip} canCast=${device.canCast} channels=${device.channelText}"
            )
            _message.value = "已保存 ${device.name}"
        }
    }

    fun addManualDevice(name: String, ip: String, controlUrl: String?) {
        val trimmed = ip.trim()
        if (trimmed.isEmpty()) {
            _message.value = "请输入 IP 地址"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            speakerRepository.addManual(name, trimmed, controlUrl?.trim()?.ifBlank { null })
            _message.value = "已保存 $trimmed"
        }
    }

    fun scan() {
        if (_scanning.value) return
        scanJob?.cancel()
        discovery = SpeakerDiscovery(getApplication())
        _discovered.value = emptyList()
        _scanning.value = true
        scanJob = viewModelScope.launch {
            try {
                val report = discovery?.scan(timeoutMs = 5000) { list ->
                    _discovered.value = list
                }
                val devices = report?.devices.orEmpty()
                _discovered.value = devices
                _castDevices.value = CastDiscovery.fromDiscovered(devices)
                AppLog.i(
                    "PlayerViewModel",
                    "扫描完成 ${devices.size} 台：" + devices.joinToString("; ") {
                        "${it.name}@${it.ip}[${it.channelText}] canCast=${it.canCast} xiaomi=${it.isLikelyXiaomi}"
                    }
                )
                AppLog.i(
                    "PlayerViewModel",
                    "统一投放设备：" + _castDevices.value.joinToString("; ") {
                        "${it.name}[${it.protocolLabel}] canPlay=${it.canPlay}"
                    }
                )
                val errors = report?.errors.orEmpty()
                if (report == null || !report.wifiConnected) {
                    _message.value = "请先连接 WiFi"
                } else if (devices.isEmpty()) {
                    _message.value = if (errors.isNotEmpty()) {
                        errors.entries.joinToString("；") { "${it.key.name}: ${it.value}" }
                    } else {
                        "未发现设备，请确认同一 WiFi 且未开启 AP 隔离"
                    }
                } else {
                    _message.value = "发现 ${devices.size} 台设备"
                }

                // 自动保存识别为小米且可投播的设备；无默认设备时自动设为默认
                val xiaomi = devices.filter {
                    it.isLikelyXiaomi &&
                        (it.canCast || it.channels.contains(SpeakerDiscovery.Channel.MIPLAY))
                }
                if (xiaomi.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val saved = xiaomi.map { speakerRepository.saveDiscovered(it) }
                            if (speakerRepository.getDefault() == null) {
                                saved.firstOrNull()?.let { speakerRepository.setDefault(it) }
                            }
                        }.onFailure { AppLog.e("PlayerViewModel", "保存扫描设备失败", it) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("PlayerViewModel", "扫描失败", e)
                _message.value = "扫描失败：${e.message}"
            } finally {
                _scanning.value = false
            }
        }
    }

    fun cancelScan() {
        discovery?.cancel()
        scanJob?.cancel()
        _scanning.value = false
    }

    fun consumeMessage() {
        _message.value = null
    }

    override fun onCleared() {
        discovery?.cancel()
        super.onCleared()
    }
}
