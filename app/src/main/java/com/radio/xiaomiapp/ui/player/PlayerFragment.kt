package com.radio.xiaomiapp.ui.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.databinding.FragmentPlayerBinding
import com.radio.xiaomiapp.player.OutputSelectionRules
import com.radio.xiaomiapp.player.OutputSelectionStore
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.ui.PlayerViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 播放器页：播放控制、设备切换、电台介绍与在线节目单
 * 0.2.0：介绍只展示真实背景，不再用标签拼接的通用文案兜底。
 * 版本：0.3.1
 */
class PlayerFragment : Fragment() {

    private var _binding: FragmentPlayerBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: PlayerViewModel
    private var adjustingVolume = false
    private var currentProgramUrl: String? = null
    /** 现场输出选择，与输出页共用同一数据源 */
    private var selection: List<OutputTarget> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPlayerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[PlayerViewModel::class.java]
        setupListeners()
        observe()
    }

    private fun setupListeners() {
        binding.btnPlayPause.setOnClickListener { handlePlayPause() }
        binding.btnStop.setOnClickListener { viewModel.stop() }
        binding.btnSelectStation.setOnClickListener {
            (activity as? MainActivity)?.beginPickForPlayer()
        }
        binding.btnAddSchedule.setOnClickListener { addAsSchedule() }
        binding.btnSelectDevice.setOnClickListener { showDeviceSelector() }
        binding.tvDeviceName.setOnClickListener { showDeviceSelector() }
        binding.btnRefreshGuide.setOnClickListener {
            Toast.makeText(requireContext(), "正在刷新节目单…", Toast.LENGTH_SHORT).show()
            viewModel.refreshProgramGuide()
        }
        binding.tvProgramUrl.setOnClickListener { openProgramUrl() }

        binding.seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvVolume.text = "$progress%"
                if (fromUser) viewModel.setVolume(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                adjustingVolume = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                adjustingVolume = false
            }
        })

        binding.tvError.setOnClickListener {
            val state = PlayerStateHolder.state.value
            if (state.stationId > 0) {
                viewModel.replay(state.stationId, liveOutputs(), state.volume)
            }
        }
    }

    /** 现场输出：用户/定时任务设定的当前选择，播放页点播与重试都以它为准 */
    private fun liveOutputs(): List<OutputTarget> {
        val selected = OutputSelectionStore.outputs(requireContext())
        if (selected.isNotEmpty()) return selected
        return PlayerStateHolder.state.value.outputTargets()
    }

    /** 输出设备名：优先会话里的真实名称，其次已保存设备，最后回落 ID */
    private fun resolveOutputName(
        target: OutputTarget,
        state: PlayerStateHolder.State
    ): String {
        val deviceId = target.deviceId ?: return target.localRoute.label
        state.outputs.firstOrNull { it.deviceId == deviceId }?.deviceName
            ?.takeIf { it.isNotBlank() }?.let { return it }
        viewModel.devices.value.firstOrNull { it.id == deviceId }?.name
            ?.takeIf { it.isNotBlank() }?.let { return it }
        return "设备#$deviceId"
    }

    private fun handlePlayPause() {
        val state = PlayerStateHolder.state.value
        when (state.status) {
            PlayerStateHolder.Status.PLAYING, PlayerStateHolder.Status.BUFFERING -> viewModel.pause()
            PlayerStateHolder.Status.PAUSED -> viewModel.resume()
            else -> {
                if (state.stationId > 0) {
                    Toast.makeText(requireContext(), "正在重新播放…", Toast.LENGTH_SHORT).show()
                    viewModel.replay(state.stationId, liveOutputs(), state.volume)
                } else {
                    (activity as? MainActivity)?.beginPickForPlayer()
                }
            }
        }
    }

    private fun addAsSchedule() {
        val state = PlayerStateHolder.state.value
        if (state.stationId <= 0) {
            Toast.makeText(requireContext(), "请先选择音频源", Toast.LENGTH_SHORT).show()
            return
        }
        (activity as? MainActivity)?.openScheduleEditor(
            state.stationId,
            OutputTarget.encode(liveOutputs())
        )
    }

    private fun PlayerStateHolder.State.outputTargets(): List<OutputTarget> =
        outputs.map { OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute) }
            .ifEmpty { OutputTarget.single(deviceId.takeIf { it > 0 }) }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlayerStateHolder.state.collect { state -> render(state) }
                }
                launch {
                    // 输出页改了设备后，这里立即重渲染，避免两页显示不一致
                    viewModel.selection.collect { targets ->
                        selection = targets
                        render(PlayerStateHolder.state.value)
                    }
                }
                launch {
                    viewModel.devices.collect { devices ->
                        val state = PlayerStateHolder.state.value
                        if (state.outputs.isEmpty()) {
                            binding.tvDeviceHint.text = if (devices.isEmpty()) {
                                getString(R.string.devices_empty).substringBefore('\n')
                            } else {
                                "${devices.size} 台已保存设备，点击选择输出"
                            }
                        }
                    }
                }
                launch {
                    viewModel.message.collect { message ->
                        if (!message.isNullOrBlank() && isAdded) {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                            viewModel.consumeMessage()
                        }
                    }
                }
                launch {
                    viewModel.station.collect { station -> renderStationDetail(station) }
                }
                launch {
                    viewModel.programGuide.collect { renderProgramGuideState() }
                }
                launch {
                    viewModel.guideLoading.collect { renderProgramGuideState() }
                }
                launch {
                    viewModel.guideError.collect { renderProgramGuideState() }
                }
            }
        }
    }

    private fun render(state: PlayerStateHolder.State) {
        val hasStation = state.stationId > 0
        binding.tvStationName.text = if (hasStation) state.stationName else getString(R.string.player_none)
        binding.tvStationMeta.text = when {
            hasStation && state.stationSubtitle.isNotBlank() -> state.stationSubtitle
            hasStation -> getString(R.string.player_mode_speaker)
            else -> getString(R.string.player_none_hint)
        }

        binding.tvStatus.text = when (state.status) {
            PlayerStateHolder.Status.IDLE -> getString(R.string.player_status_idle)
            PlayerStateHolder.Status.CONNECTING -> getString(R.string.player_status_connecting)
            PlayerStateHolder.Status.BUFFERING -> getString(R.string.player_status_buffering)
            PlayerStateHolder.Status.PLAYING -> getString(R.string.player_status_playing)
            PlayerStateHolder.Status.PAUSED -> getString(R.string.player_status_paused)
            PlayerStateHolder.Status.ERROR -> getString(R.string.player_status_error)
        }

        val playing = state.status == PlayerStateHolder.Status.PLAYING ||
            state.status == PlayerStateHolder.Status.BUFFERING
        binding.btnPlayPause.text = if (playing) getString(R.string.player_pause) else getString(R.string.player_play)
        binding.btnPlayPause.setIconResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)

        // 与输出页使用同一条展示规则：现场选择优先，保证两页设备名一致
        val sessionTargets = state.outputs.map {
            OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
        }
        val shown = OutputSelectionRules.displayOutputs(sessionTargets, selection)
        val names = shown.map { resolveOutputName(it, state) }
        val outputNames = names.joinToString(" + ")
        binding.tvDeviceName.text = when {
            shown.size > 1 -> "$outputNames（${shown.size} 个输出）"
            shown.size == 1 -> outputNames
            else -> getString(R.string.player_device_local)
        }
        binding.tvDeviceHint.text = if (shown.isNotEmpty()) {
            shown.mapIndexed { index, target -> "${names[index]} ${target.channels.label}" }
                .joinToString(" · ")
        } else {
            getString(R.string.player_select_device)
        }

        if (!adjustingVolume) {
            binding.seekVolume.progress = state.volume
            binding.tvVolume.text = "${state.volume}%"
        }

        val error = state.error
        if (error.isNullOrBlank()) {
            binding.tvError.visibility = View.GONE
        } else {
            binding.tvError.visibility = View.VISIBLE
            binding.tvError.text = error
        }
    }

    private fun renderStationDetail(station: RadioStation?) {
        if (station == null) {
            binding.tvStationDesc.text = getString(R.string.player_none_hint)
            binding.tvProgramUrl.visibility = View.GONE
            currentProgramUrl = null
            renderProgramGuideState()
            return
        }
        val description = station.description?.takeIf { it.isNotBlank() }
        binding.tvStationDesc.text = description ?: "暂无介绍"
        currentProgramUrl = listOfNotNull(station.programUrl, station.website)
            .firstOrNull { it.startsWith("http", true) }
        val url = currentProgramUrl
        if (url == null) {
            binding.tvProgramUrl.visibility = View.GONE
        } else {
            binding.tvProgramUrl.visibility = View.VISIBLE
            binding.tvProgramUrl.text = "节目单/官网：$url"
        }
        renderProgramGuideState()
    }

    private fun renderProgramGuideState() {
        val loading = viewModel.guideLoading.value
        val error = viewModel.guideError.value
        val guide = viewModel.programGuide.value
        binding.btnRefreshGuide.isEnabled = !loading
        when {
            loading -> {
                binding.tvProgramStatus.text = getString(R.string.player_program_loading)
                binding.tvProgramText.visibility = View.GONE
            }
            error != null -> {
                binding.tvProgramStatus.text = error
                binding.tvProgramText.visibility = View.GONE
            }
            guide != null -> {
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(guide.fetchedAt))
                binding.tvProgramStatus.text = "更新于 $time · 播放中每 10 分钟自动刷新"
                binding.tvProgramText.text = guide.text
                binding.tvProgramText.visibility = View.VISIBLE
            }
            else -> {
                binding.tvProgramStatus.text = getString(
                    if (currentProgramUrl == null) R.string.player_program_no_url
                    else R.string.player_program_empty
                )
                binding.tvProgramText.visibility = View.GONE
            }
        }
        // 未选电台时保留引导文案
        if (PlayerStateHolder.state.value.stationId <= 0) {
            binding.tvProgramStatus.text = getString(R.string.player_program_empty)
        }
    }

    private fun openProgramUrl() {
        val url = currentProgramUrl ?: return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            AppLog.w("PlayerFragment", "无法打开节目单地址 $url", it)
            Toast.makeText(requireContext(), "无法打开浏览器：$url", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDeviceSelector() {
        // 所有输出选择、扫描与设备管理统一到“输出”标签页
        (activity as? MainActivity)?.openOutputTab()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
