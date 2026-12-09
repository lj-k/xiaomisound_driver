package com.radio.xiaomiapp.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.ui.PlayerViewModel
import com.radio.xiaomiapp.ui.PlaybackState

/**
 * 播放器 Fragment
 * version: 0.0.1
 */
class PlayerFragment : Fragment() {

    private lateinit var viewModel: PlayerViewModel

    // UI Components
    private lateinit var tvStationName: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnPlayPause: MaterialButton
    private lateinit var btnStop: MaterialButton
    private lateinit var btnSelectSource: MaterialButton
    private lateinit var btnSelectDevice: MaterialButton
    private lateinit var btnScanSpeakers: MaterialButton
    private lateinit var tvDeviceName: TextView
    private lateinit var volumeSeek: SeekBar

    // 选择器列表
    private var sourceList: List<RadioSource> = emptyList()
    private var deviceList: List<SpeakerDevice> = emptyList()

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
        btnPlayPause.setOnClickListener {
            viewModel.togglePlayPause()
        }

        btnStop.setOnClickListener {
            viewModel.stop()
        }

        btnSelectSource.setOnClickListener {
            showSourceSelector()
        }

        btnSelectDevice.setOnClickListener {
            showDeviceSelector()
        }

        btnScanSpeakers.setOnClickListener {
            viewModel.scanSpeakers()
        }

        volumeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    viewModel.setVolume(progress / 100f)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun observeData() {
        // 播放状态
        viewModel.playbackState.observe(viewLifecycleOwner) { state ->
            updatePlaybackUI(state)
        }

        // 当前源
        viewModel.currentSource.observe(viewLifecycleOwner) { source ->
            tvStationName.text = source?.name ?: getString(R.string.player_no_source)
        }

        // 当前设备
        viewModel.currentDevice.observe(viewLifecycleOwner) { device ->
            tvDeviceName.text = if (device != null) {
                getString(R.string.player_connected_speaker, device.name)
            } else {
                // 检查默认设备
                viewModel.defaultDevice.observe(viewLifecycleOwner) { def ->
                    tvDeviceName.text = if (def != null) {
                        getString(R.string.player_connected_speaker, def.name)
                    } else {
                        getString(R.string.player_local_device)
                    }
                }
                getString(R.string.player_local_device)
            }
        }

        // 在线设备列表
        viewModel.onlineDevices.observe(viewLifecycleOwner) { devices ->
            deviceList = devices
        }

        // 扫描状态
        viewModel.isScanning.observe(viewLifecycleOwner) { scanning ->
            btnScanSpeakers.isEnabled = !scanning
            btnScanSpeakers.text = if (scanning) "扫描中..." else getString(R.string.devices_scan_button)
        }

        // 发现的设备
        viewModel.discoveredDevices.observe(viewLifecycleOwner) { discovered ->
            discovered.forEach { device ->
                viewModel.saveDiscoveredDevice(device)
            }
        }

        // 错误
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

    private fun updatePlaybackUI(state: PlaybackState?) {
        when (state) {
            PlaybackState.PLAYING -> {
                tvStatus.text = getString(R.string.player_playing)
                btnPlayPause.text = "暂停"
            }
            PlaybackState.PAUSED -> {
                tvStatus.text = getString(R.string.player_paused)
                btnPlayPause.text = "播放"
            }
            PlaybackState.STOPPED -> {
                tvStatus.text = getString(R.string.player_stopped)
                btnPlayPause.text = "播放"
            }
            PlaybackState.BUFFERING -> {
                tvStatus.text = getString(R.string.player_buffering)
                btnPlayPause.text = "暂停"
            }
            PlaybackState.CONNECTING -> {
                tvStatus.text = getString(R.string.player_connecting_speaker)
            }
            PlaybackState.ERROR -> {
                tvStatus.text = getString(R.string.player_stopped)
            }
            null -> {
                tvStatus.text = getString(R.string.player_stopped)
                btnPlayPause.text = "播放"
            }
        }
    }

    private fun showSourceSelector() {
        // 需要从SourceViewModel获取数据，这里简化处理
        val context = context ?: return
        val items = (0 until 10).map { "电台 $it" }.toTypedArray() // 占位
        MaterialAlertDialogBuilder(context)
            .setTitle(getString(R.string.player_select_source))
            .setItems(items) { _, which ->
                // 选择源后播放
            }
            .show()
    }

    private fun showDeviceSelector() {
        val context = context ?: return
        val allDevices = mutableListOf<SpeakerDevice?>(null) // null表示本地
        allDevices.addAll(deviceList)

        val deviceNames = allDevices.map { device ->
            device?.let { "${it.name} (${it.ipAddress})" } ?: getString(R.string.player_local_device)
        }.toTypedArray()

        MaterialAlertDialogBuilder(context)
            .setTitle(getString(R.string.player_select_device))
            .setItems(deviceNames) { _, which ->
                if (which == 0) {
                    viewModel.switchToLocal()
                } else {
                    allDevices[which]?.let { viewModel.switchToSpeaker(it) }
                }
            }
            .show()
    }

    companion object {
        fun newInstance(): PlayerFragment = PlayerFragment()
    }
}
