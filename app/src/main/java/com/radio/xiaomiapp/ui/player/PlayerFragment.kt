package com.radio.xiaomiapp.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.databinding.FragmentPlayerBinding
import com.radio.xiaomiapp.ui.PlaybackState
import com.radio.xiaomiapp.ui.PlayerViewModel
import com.radio.xiaomiapp.ui.SourcesViewModel
import com.radio.xiaomiapp.ui.sources.RadioSourceAdapter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 播放器 Fragment —— 中央大按钮 + 音量 + 设备选择 + 扫描。
 */
class PlayerFragment : Fragment(R.layout.fragment_player) {

    companion object { const val TAG = "PlayerFragment" }

    private var _binding: FragmentPlayerBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PlayerViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPlayerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupControls()
        observeState()
    }

    private fun setupControls() {
        binding.btnPlayPause.setOnClickListener { viewModel.togglePlayPause() }
        binding.btnStop.setOnClickListener { viewModel.stop() }
        binding.seekVolume.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) viewModel.setVolume(progress)
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        binding.btnSelectSource.setOnClickListener { showSourcePicker() }
        binding.btnSelectDevice.setOnClickListener { showDevicePicker() }
        binding.btnScanSpeaker.setOnClickListener { viewModel.scanSpeakers() }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.playbackState.observe(viewLifecycleOwner) { state ->
                    renderState(state)
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.currentSource.observe(viewLifecycleOwner) { src ->
                    binding.textStationName.text = src?.name ?: getString(R.string.player_no_source)
                    binding.textStationMeta.text = src?.streamUrl ?: ""
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.playbackMode.observe(viewLifecycleOwner) { mode ->
                    binding.textDeviceStatus.text = when (mode) {
                        com.radio.xiaomiapp.player.PlaybackMode.LOCAL ->
                            getString(R.string.player_mode_local)
                        com.radio.xiaomiapp.player.PlaybackMode.SPEAKER ->
                            getString(R.string.player_mode_speaker)
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.scanning.collectLatest { scanning ->
                    binding.btnScanSpeaker.isEnabled = !scanning
                    binding.btnScanSpeaker.text = if (scanning) getString(R.string.player_scanning) else getString(R.string.player_scan_speakers)
                }
            }
        }
    }

    private fun renderState(state: PlaybackState) {
        binding.btnPlayPause.setIconResource(
            when (state) {
                PlaybackState.PLAYING -> R.drawable.ic_media_play
                else -> R.drawable.ic_media_play
            }
        )
        binding.textStatus.text = when (state) {
            PlaybackState.PLAYING -> getString(R.string.state_playing)
            PlaybackState.PAUSED -> getString(R.string.state_paused)
            PlaybackState.STOPPED -> getString(R.string.state_stopped)
            PlaybackState.BUFFERING -> getString(R.string.state_buffering)
            PlaybackState.CONNECTING -> getString(R.string.state_connecting)
            PlaybackState.ERROR -> getString(R.string.state_error)
        }
    }

    private fun showSourcePicker() {
        // 简单实现：弹出对话框列出所有电台源
        val app = com.radio.xiaomiapp.RadioApplication.getInstance(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            val sources = app.radioSourceRepository.getAllSources()
                .collect { list ->
                    if (list.isEmpty()) {
                        Toast.makeText(requireContext(), getString(R.string.toast_no_sources), Toast.LENGTH_SHORT).show()
                        return@collect
                    }
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.player_select_source)
                        .setItems(list.map { it.name }.toTypedArray()) { _, which ->
                            viewModel.play(list[which], viewModel.currentSpeaker.value)
                        }
                        .setNegativeButton(R.string.common_cancel, null)
                        .show()
                }
        }
    }

    private fun showDevicePicker() {
        viewLifecycleOwner.lifecycleScope.launch {
            val devices = viewModel.discoveredDevices.value
            val withLocal = listOf<SpeakerDevice?>(null) + devices
            val labels = withLocal.map { d ->
                if (d == null) getString(R.string.player_mode_local) else "${d.name} (${d.ipAddress})"
            }.toTypedArray()

            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.player_select_device)
                .setItems(labels) { _, which ->
                    val device = withLocal[which]
                    if (device == null) viewModel.switchToLocal() else viewModel.switchToSpeaker(device)
                }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
