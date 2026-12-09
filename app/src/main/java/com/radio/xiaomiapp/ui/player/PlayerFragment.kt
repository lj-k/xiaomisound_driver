package com.radio.xiaomiapp.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.ui.PlaybackState
import com.radio.xiaomiapp.ui.PlayerViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 播放器 Fragment
 * version: 0.0.1
 */
class PlayerFragment : Fragment() {

    private lateinit var viewModel: PlayerViewModel

    private lateinit var tvStationName: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnPlayPause: MaterialButton
    private lateinit var btnStop: MaterialButton
    private lateinit var btnSelectSource: MaterialButton
    private lateinit var btnSelectDevice: MaterialButton
    private lateinit var btnScanSpeakers: MaterialButton
    private lateinit var tvDeviceName: TextView
    private lateinit var volumeSeek: SeekBar

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_player, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel = ViewModelProvider(requireActivity())[PlayerViewModel::class.java]

        bindViews(view)
        setupListeners()
        observeData()
    }

    private fun bindViews(view: View) {
        tvStationName = view.findViewById(R.id.tv_station_name)
        tvStatus = view.findViewById(R.id.tv_status)
        btnPlayPause = view.findViewById(R.id.btn_play_pause)
        btnStop = view.findViewById(R.id.btn_stop)
        btnSelectSource = view.findViewById(R.id.btn_select_source)
        btnSelectDevice = view.findViewById(R.id.btn_select_device)
        btnScanSpeakers = view.findViewById(R.id.btn_scan_speakers)
        tvDeviceName = view.findViewById(R.id.tv_device_name)
        volumeSeek = view.findViewById(R.id.seek_volume)
    }

    private fun setupListeners() {
        btnPlayPause.setOnClickListener { viewModel.togglePlayPause() }
        btnStop.setOnClickListener { viewModel.stop() }
        btnSelectSource.setOnClickListener { showSourceSelector() }
        btnSelectDevice.setOnClickListener { showDeviceSelector() }
        btnScanSpeakers.setOnClickListener { viewModel.scanSpeakers() }
        volumeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) viewModel.setVolume(progress / 100f)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun observeData() {
        viewModel.playbackState.observe(viewLifecycleOwner) { state ->
            when (state) {
                PlaybackState.PLAYING -> {
                    tvStatus.text = getString(R.string.player_playing)
                    btnPlayPause.text = "暂停"
                }
                PlaybackState.PAUSED -> {
                    tvStatus.text = getString(R.string.player_paused)
                    btnPlayPause.text = "播放"
                }
                PlaybackState.CONNECTING -> {
                    tvStatus.text = getString(R.string.player_connecting_speaker)
                }
                else -> {
                    tvStatus.text = getString(R.string.player_stopped)
                    btnPlayPause.text = "播放"
                }
            }
        }

        viewModel.currentSource.observe(viewLifecycleOwner) { source ->
            tvStationName.text = source?.name ?: getString(R.string.player_no_source)
        }

        viewModel.currentDevice.observe(viewLifecycleOwner) { device ->
            tvDeviceName.text = if (device != null) {
                getString(R.string.player_connected_speaker, device.name)
            } else {
                getString(R.string.player_local_device)
            }
        }

        // 用 lifecycleScope 收集 Flow
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.defaultDevice.collectLatest { default ->
                if (default != null) {
                    tvDeviceName.text = getString(R.string.player_connected_speaker, default.name)
                }
            }
        }

        viewModel.isScanning.observe(viewLifecycleOwner) { scanning ->
            btnScanSpeakers.isEnabled = !scanning
            btnScanSpeakers.text = if (scanning) "扫描中..." else getString(R.string.devices_scan_button)
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            error?.let {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.common_error))
                    .setMessage(it)
                    .setPositiveButton(getString(R.string.common_ok), null)
                    .show()
                viewModel.clearError()
            }
        }
    }

    private fun showSourceSelector() {
        val items = arrayOf("电台 1", "电台 2", "电台 3")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.player_select_source))
            .setItems(items, null)
            .show()
    }

    private fun showDeviceSelector() {
        val items = arrayOf(getString(R.string.player_local_device))
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.player_select_device))
            .setItems(items, null)
            .show()
    }

    companion object {
        fun newInstance(): PlayerFragment = PlayerFragment()
    }
}
