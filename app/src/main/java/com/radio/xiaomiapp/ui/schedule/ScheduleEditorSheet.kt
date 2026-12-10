package com.radio.xiaomiapp.ui.schedule

import android.app.Dialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.SeekBar
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.databinding.SheetScheduleEditBinding
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.ScheduleViewModel
import kotlinx.coroutines.launch

/**
 * 定时任务新增/编辑
 * 版本：0.1.0
 */
class ScheduleEditorSheet : DialogFragment() {

    companion object {
        private const val ARG_TASK_ID = "task_id"
        private const val ARG_STATION_ID = "station_id"
        private const val ARG_DEVICE_ID = "device_id"

        fun newInstance(taskId: Long, stationId: Long, deviceId: Long): ScheduleEditorSheet =
            ScheduleEditorSheet().apply {
                arguments = Bundle().apply {
                    putLong(ARG_TASK_ID, taskId)
                    putLong(ARG_STATION_ID, stationId)
                    putLong(ARG_DEVICE_ID, deviceId)
                }
            }
    }

    private var _binding: SheetScheduleEditBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ScheduleViewModel
    private var taskId = 0L
    private var editingTask: ScheduleTask? = null
    private var stationId = -1L
    private var stationName = ""
    private var speakerId: Long? = null
    private var speakerName = "手机本地"
    private var repeatMode = ScheduleTask.REPEAT_DAILY
    private var startTime = "08:00"
    private var stopTime = "08:30"
    private var customDays = 0
    private var initialized = false
    private var userChoseDevice = false

    private val repeatLabels by lazy {
        arrayOf(
            getString(R.string.repeat_once),
            getString(R.string.repeat_daily),
            getString(R.string.repeat_weekdays),
            getString(R.string.repeat_weekends),
            getString(R.string.repeat_custom)
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetScheduleEditBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[ScheduleViewModel::class.java]
        taskId = arguments?.getLong(ARG_TASK_ID) ?: 0L

        setupRepeat()
        setupChips()
        setupListeners()

        if (taskId > 0) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    viewModel.tasks.collect { tasks ->
                        val task = tasks.firstOrNull { it.id == taskId }
                        if (task != null && !initialized) {
                            applyTask(task)
                            initialized = true
                        }
                    }
                }
            }
        } else {
            prefillFromPlayer()
            updateStationLabel()
            updateDeviceLabel()
            initialized = true
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.stations.collect { stations ->
                    if (stationId > 0 && stationName.isBlank()) {
                        stations.firstOrNull { it.id == stationId }?.let { stationName = it.name }
                        updateStationLabel()
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.devices.collect { devices ->
                    if (speakerId != null) {
                        devices.firstOrNull { it.id == speakerId }?.let { speakerName = it.name }
                    }
                    updateDeviceLabel()
                }
            }
        }
        // 新建任务未指定设备时，回退到默认设备（不覆盖用户手选）
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.defaultDevice.collect { device ->
                    if (taskId == 0L && !userChoseDevice && speakerId == null && device != null && device.canCast) {
                        speakerId = device.id
                        speakerName = device.name
                        updateDeviceLabel()
                    }
                }
            }
        }
    }

    private fun prefillFromPlayer() {
        val state = PlayerStateHolder.state.value
        stationId = arguments?.getLong(ARG_STATION_ID, -1) ?: -1
        if (stationId <= 0 && state.stationId > 0) stationId = state.stationId
        if (stationId > 0) {
            stationName = state.stationName.takeIf { state.stationId == stationId } ?: ""
            binding.etName.setText("${stationName.ifBlank { "定时" }} 定时播放".trim())
        }
        val argDevice = arguments?.getLong(ARG_DEVICE_ID, -1) ?: -1
        speakerId = when {
            argDevice > 0 -> argDevice
            state.deviceId > 0 && state.stationId == stationId -> state.deviceId
            else -> null
        }
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        binding.seekVolume.progress = state.volume
    }

    private fun applyTask(task: ScheduleTask) {
        editingTask = task
        binding.etName.setText(task.name)
        stationId = task.sourceId
        speakerId = task.speakerId
        startTime = task.startTime
        stopTime = task.stopTime
        repeatMode = task.repeatMode
        customDays = task.customDays
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        binding.switchEnabled.isChecked = task.isEnabled
        binding.seekVolume.progress = task.volume
        selectRepeat(repeatMode)
        applyChips(customDays)
        updateStationLabel()
        updateDeviceLabel()
    }

    private fun setupRepeat() {
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, repeatLabels)
        binding.etRepeat.setAdapter(adapter)
        binding.etRepeat.setOnClickListener { binding.etRepeat.showDropDown() }
        binding.etRepeat.setOnItemClickListener { _, _, position, _ ->
            repeatMode = when (position) {
                0 -> ScheduleTask.REPEAT_ONCE
                1 -> ScheduleTask.REPEAT_DAILY
                2 -> ScheduleTask.REPEAT_WEEKDAYS
                3 -> ScheduleTask.REPEAT_WEEKENDS
                else -> ScheduleTask.REPEAT_CUSTOM
            }
            binding.etRepeat.setText(repeatLabels[position], false)
            binding.chipDays.visibility =
                if (repeatMode == ScheduleTask.REPEAT_CUSTOM) View.VISIBLE else View.GONE
        }
        selectRepeat(repeatMode)
    }

    private fun selectRepeat(mode: String) {
        val index = when (mode) {
            ScheduleTask.REPEAT_ONCE -> 0
            ScheduleTask.REPEAT_WEEKDAYS -> 2
            ScheduleTask.REPEAT_WEEKENDS -> 3
            ScheduleTask.REPEAT_CUSTOM -> 4
            else -> 1
        }
        binding.etRepeat.setText(repeatLabels[index], false)
        binding.chipDays.visibility = if (mode == ScheduleTask.REPEAT_CUSTOM) View.VISIBLE else View.GONE
    }

    private fun setupChips() {
        val chips = listOf(
            binding.dayMon to TimeUtils.DAY_MON,
            binding.dayTue to TimeUtils.DAY_TUE,
            binding.dayWed to TimeUtils.DAY_WED,
            binding.dayThu to TimeUtils.DAY_THU,
            binding.dayFri to TimeUtils.DAY_FRI,
            binding.daySat to TimeUtils.DAY_SAT,
            binding.daySun to TimeUtils.DAY_SUN
        )
        chips.forEach { (chip, bit) ->
            chip.setOnCheckedChangeListener { _, checked ->
                customDays = if (checked) customDays or bit else customDays and bit.inv()
            }
        }
    }

    private fun applyChips(mask: Int) {
        val chips = listOf(
            binding.dayMon to TimeUtils.DAY_MON,
            binding.dayTue to TimeUtils.DAY_TUE,
            binding.dayWed to TimeUtils.DAY_WED,
            binding.dayThu to TimeUtils.DAY_THU,
            binding.dayFri to TimeUtils.DAY_FRI,
            binding.daySat to TimeUtils.DAY_SAT,
            binding.daySun to TimeUtils.DAY_SUN
        )
        chips.forEach { (chip, bit) -> chip.isChecked = (mask and bit) != 0 }
    }

    private fun setupListeners() {
        binding.btnStation.setOnClickListener { pickStation() }
        binding.btnDevice.setOnClickListener { pickDevice() }
        binding.btnStartTime.setOnClickListener { pickTime(true) }
        binding.btnStopTime.setOnClickListener { pickTime(false) }
        binding.btnSave.setOnClickListener { save() }
    }

    private fun pickStation() {
        val dialog = StationPickerDialog()
        dialog.onPick = { station ->
            stationId = station.id
            stationName = station.name
            updateStationLabel()
            if (binding.etName.text.isNullOrBlank()) {
                binding.etName.setText("${station.name} 定时播放")
            }
        }
        dialog.show(parentFragmentManager, "station_picker")
    }

    private fun pickDevice() {
        userChoseDevice = true
        val devices = viewModel.devices.value
        val names = mutableListOf(getString(R.string.schedule_local))
        names += devices.map { it.name }
        android.app.AlertDialog.Builder(requireContext())
            .setTitle(R.string.schedule_device)
            .setItems(names.toTypedArray()) { _, which ->
                if (which == 0) {
                    speakerId = null
                    speakerName = getString(R.string.schedule_local)
                } else {
                    val device = devices[which - 1]
                    if (!device.canCast) {
                        Toast.makeText(requireContext(), R.string.devices_no_dlna, Toast.LENGTH_LONG).show()
                        return@setItems
                    }
                    speakerId = device.id
                    speakerName = device.name
                }
                updateDeviceLabel()
            }
            .show()
    }

    private fun pickTime(isStart: Boolean) {
        val current = if (isStart) startTime else stopTime
        val parts = current.split(":")
        TimePickerDialog(
            requireContext(),
            { _, hour, minute ->
                val value = String.format(java.util.Locale.US, "%02d:%02d", hour, minute)
                if (isStart) {
                    startTime = value
                    binding.btnStartTime.text = value
                } else {
                    stopTime = value
                    binding.btnStopTime.text = value
                }
            },
            parts.getOrNull(0)?.toIntOrNull() ?: 8,
            parts.getOrNull(1)?.toIntOrNull() ?: 0,
            true
        ).show()
    }

    private fun updateStationLabel() {
        binding.btnStation.text = if (stationId > 0 && stationName.isNotBlank()) {
            "${getString(R.string.schedule_station)}：$stationName"
        } else {
            getString(R.string.schedule_station)
        }
    }

    private fun updateDeviceLabel() {
        binding.btnDevice.text = "${getString(R.string.schedule_device)}：$speakerName"
    }

    private fun save() {
        if (stationId <= 0) {
            Toast.makeText(requireContext(), "请选择电台", Toast.LENGTH_SHORT).show()
            return
        }
        if (viewModel.stations.value.none { it.id == stationId }) {
            Toast.makeText(requireContext(), R.string.schedule_no_station, Toast.LENGTH_LONG).show()
            return
        }
        if (TimeUtils.parseTime(startTime) == null || TimeUtils.parseTime(stopTime) == null) {
            Toast.makeText(requireContext(), R.string.schedule_invalid_time, Toast.LENGTH_SHORT).show()
            return
        }
        if (repeatMode == ScheduleTask.REPEAT_CUSTOM && customDays == 0) {
            Toast.makeText(requireContext(), "请选择重复的星期", Toast.LENGTH_SHORT).show()
            return
        }
        val name = binding.etName.text?.toString()?.trim().orEmpty()
            .ifBlank { "${stationName.ifBlank { "定时" }} 定时播放" }
        val enabled = binding.switchEnabled.isChecked
        val volume = binding.seekVolume.progress

        val task = (editingTask ?: ScheduleTask(name = name, sourceId = stationId, startTime = startTime, stopTime = stopTime))
            .copy(
                name = name,
                sourceId = stationId,
                speakerId = speakerId,
                startTime = startTime,
                stopTime = stopTime,
                repeatMode = repeatMode,
                customDays = customDays,
                isEnabled = enabled,
                volume = volume,
                updatedAt = System.currentTimeMillis()
            )

        viewModel.save(task) { id ->
            val next = if (enabled) {
                TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays)
            } else null
            val text = if (next != null) {
                getString(R.string.schedule_saved_fmt, TimeUtils.formatDateTime(next))
            } else {
                getString(R.string.common_save)
            }
            Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            val metrics = resources.displayMetrics
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                (metrics.heightPixels * 0.9).toInt()
            )
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
