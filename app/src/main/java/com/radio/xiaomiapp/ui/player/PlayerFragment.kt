package com.radio.xiaomiapp.ui.player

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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.databinding.FragmentPlayerBinding
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.ui.PlayerViewModel
import com.radio.xiaomiapp.ui.devices.DevicesActivity
import kotlinx.coroutines.launch

/**
 * 播放器页
 * 版本：0.1.4
 */
class PlayerFragment : Fragment() {

    private var _binding: FragmentPlayerBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: PlayerViewModel
    private var adjustingVolume = false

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
                viewModel.replay(state.stationId, state.deviceId.takeIf { it > 0 }, state.volume)
            }
        }
    }

    private fun handlePlayPause() {
        val state = PlayerStateHolder.state.value
        when (state.status) {
            PlayerStateHolder.Status.PLAYING, PlayerStateHolder.Status.BUFFERING -> viewModel.pause()
            PlayerStateHolder.Status.PAUSED -> viewModel.resume()
            else -> {
                if (state.stationId > 0) {
                    val deviceId = state.deviceId.takeIf { it > 0 }
                    Toast.makeText(requireContext(), "正在重新播放…", Toast.LENGTH_SHORT).show()
                    viewModel.replay(state.stationId, deviceId, state.volume)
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
            state.deviceId.takeIf { it > 0 }
        )
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlayerStateHolder.state.collect { state -> render(state) }
                }
                launch {
                    viewModel.devices.collect { devices ->
                        val state = PlayerStateHolder.state.value
                        if (state.deviceId <= 0) {
                            binding.tvDeviceHint.text = if (devices.isEmpty()) {
                                getString(R.string.devices_empty).substringBefore('\n')
                            } else {
                                "${devices.size} 台已保存设备，点击切换"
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

        binding.tvDeviceName.text = if (state.deviceId > 0) state.deviceName else getString(R.string.player_device_local)
        binding.tvDeviceHint.text = if (state.deviceId > 0) {
            getString(R.string.player_mode_speaker)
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

    private fun showDeviceSelector() {
        val devices = viewModel.devices.value
        val names = mutableListOf<String>()
        names += getString(R.string.player_device_local)
        names += devices.map { it.name }
        names += "小米妙播 / 系统输出"
        names += getString(R.string.devices_title) + " / 扫描"

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.player_select_device)
            .setItems(names.toTypedArray()) { _, which ->
                when {
                    which == 0 -> viewModel.switchDevice(null)
                    which == devices.size + 2 -> startActivity(
                        android.content.Intent(requireContext(), DevicesActivity::class.java)
                    )
                    which == devices.size + 1 -> openMiPlayOrHint()
                    else -> {
                        val device = devices[which - 1]
                        if (!device.canCast) {
                            Toast.makeText(
                                requireContext(),
                                R.string.devices_no_dlna,
                                Toast.LENGTH_LONG
                            ).show()
                            return@setItems
                        }
                        viewModel.switchDevice(device)
                    }
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /** 小米妙播：优先调用系统内置 SDK，失败时说明官方入口 */
    private fun openMiPlayOrHint() {
        if (viewModel.openMiPlayPicker()) {
            Toast.makeText(requireContext(), "已打开小米妙播设备选择", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("小米妙播 / 系统输出")
            .setMessage(
                "当前系统未提供可调用的妙播 SDK。\n\n" +
                    "可在下拉控制中心的“小米妙播”里选择音箱；本应用已适配 MediaSession，" +
                    "播放时也可从通知栏/锁屏媒体卡片的输出按钮选择妙播设备。\n\n" +
                    "如需本应用内直接列出妙播设备，需要集成小米未公开分发的 miplay-open-sdk。"
            )
            .setPositiveButton(R.string.common_ok, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
