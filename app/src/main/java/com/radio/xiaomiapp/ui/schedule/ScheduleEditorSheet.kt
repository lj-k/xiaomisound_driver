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
 * 0.2.0：输出设备允许 DLNA 与小米妙播直连，不再把无线音箱误判为“无 DLNA 地址”。
 * 版本：0.2.0
 */
class ScheduleEditorSheet : DialogFragment() {

    companion object {
        private const val ARG_TASK_ID = "task_id"
        private const val ARG_STATION_ID = "station_id"
        private const val ARG_DEVICE_ID = "device_id"

        private const val KEY_DRAFT = "draft"
        private const val KEY_STATION_ID = "d_station_id"
        private const val KEY_STATION_NAME = "d_station_name"
        private const val KEY_SPEAKER_ID = "d_speaker_id"
        private const val KEY_SPEAKER_NAME = "d_speaker_name"
        private const val KEY_START = "d_start"
        private const val KEY_STOP = "d_stop"
        private const val KEY_REPEAT = "d_repeat"
        private const val KEY_DAYS = "d_days"
        private const val KEY_USER_DEVICE = "d_user_device"
        private const val KEY_NAME = "d_name"
        private const val KEY_ENABLED = "d_enabled"
        private const val KEY_VOLUME = "d_volume"
        private const val KEY_PRELOAD = "d_preload"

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
    private var preloadMinutes = 2
    private var customDays = 0
    private var initialized = false
    private var userChoseDevice = false
    private var saving = false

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
        setupPickers()

        val restored = restoreDraft(savedInstanceState)
        if (taskId > 0) {
            // 先同步尝试取已有任务，保证旋转后编辑不会退化为“新增”
            viewModel.tasks.value.firstOrNull { it.id == taskId }?.let { editingTask = it }
            if (!restored) {
                viewLifecycleOwner.lifecycleScope.launch {
                    viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        viewModel.tasks.collect { tasks ->
                            val task = tasks.firstOrNull { it.id == taskId }
                            if (task != null) {
                                if (editingTask == null) editingTask = task
                                if (!initialized) {
                                    applyTask(task)
                                    initialized = true
                                }
                            }
                        }
                    }
                }
            }
            if (restored) initialized = editingTask != null
        } else if (restored) {
            initialized = true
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
                    if (taskId == 0L && !userChoseDevice && speakerId == null &&
                        device != null && (device.canCast || device.supportsMiPlay)
                    ) {
                        speakerId = device.id
                        speakerName = device.name
                        updateDeviceLabel()
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.message.collect { message ->
                    if (!message.isNullOrBlank()) {
                        saving = false
                        _binding?.btnSave?.isEnabled = true
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                        viewModel.consumeMessage()
                    }
                }
            }
        }
    }

    /** 选台使用 FragmentResult 回传，避免旋转/重建后回调丢失 */
    private fun setupPickers() {
        parentFragmentManager.setFragmentResultListener(
            StationPickerDialog.RESULT_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            val id = bundle.getLong(StationPickerDialog.KEY_STATION_ID, -1)
            val name = bundle.getString(StationPickerDialog.KEY_STATION_NAME).orEmpty()
            if (id > 0) {
                stationId = id
                stationName = name
                updateStationLabel()
                if (binding.etName.text.isNullOrBlank()) {
                    binding.etName.setText("${name.ifBlank { "定时" }} 定时播放")
                }
            }
        }
    }

    private fun saveDraft(outState: Bundle) {
        outState.putBoolean(KEY_DRAFT, true)
        outState.putLong(KEY_STATION_ID, stationId)
        outState.putString(KEY_STATION_NAME, stationName)
        outState.putLong(KEY_SPEAKER_ID, speakerId ?: -1L)
        outState.putString(KEY_SPEAKER_NAME, speakerName)
        outState.putString(KEY_START, startTime)
        outState.putString(KEY_STOP, stopTime)
        outState.putString(KEY_REPEAT, repeatMode)
        outState.putInt(KEY_DAYS, customDays)
        outState.putBoolean(KEY_USER_DEVICE, userChoseDevice)
        outState.putString(KEY_NAME, binding.etName.text?.toString().orEmpty())
        outState.putBoolean(KEY_ENABLED, binding.switchEnabled.isChecked)
        outState.putInt(KEY_VOLUME, binding.seekVolume.progress)
        outState.putInt(KEY_PRELOAD, binding.etPreloadMinutes.text?.toString()?.toIntOrNull() ?: preloadMinutes)
    }

    private fun restoreDraft(saved: Bundle?): Boolean {
        if (saved == null || !saved.getBoolean(KEY_DRAFT, false)) return false
        stationId = saved.getLong(KEY_STATION_ID, -1)
        stationName = saved.getString(KEY_STATION_NAME).orEmpty()
        speakerId = saved.getLong(KEY_SPEAKER_ID, -1L).takeIf { it > 0 }
        speakerName = saved.getString(KEY_SPEAKER_NAME) ?: "手机本地"
        startTime = saved.getString(KEY_START) ?: "08:00"
        stopTime = saved.getString(KEY_STOP) ?: "08:30"
        repeatMode = saved.getString(KEY_REPEAT) ?: ScheduleTask.REPEAT_DAILY
        customDays = saved.getInt(KEY_DAYS, 0)
        userChoseDevice = saved.getBoolean(KEY_USER_DEVICE, false)
        binding.etName.setText(saved.getString(KEY_NAME).orEmpty())
        binding.switchEnabled.isChecked = saved.getBoolean(KEY_ENABLED, true)
        binding.seekVolume.progress = saved.getInt(KEY_VOLUME, 50)
        preloadMinutes = saved.getInt(KEY_PRELOAD, 2)
        binding.etPreloadMinutes.setText(preloadMinutes.toString())
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        selectRepeat(repeatMode)
        applyChips(customDays)
        updateStationLabel()
        updateDeviceLabel()
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (_binding != null) saveDraft(outState)
        super.onSaveInstanceState(outState)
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
        binding.etPreloadMinutes.setText(preloadMinutes.toString())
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
        preloadMinutes = task.preloadMinutes
        binding.etPreloadMinutes.setText(preloadMinutes.toString())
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
        StationPickerDialog().show(parentFragmentManager, "station_picker")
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
                    if (!device.canCast && !device.supportsMiPlay) {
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
        if (saving) return
        if (taskId > 0 && editingTask == null) {
            Toast.makeText(requireContext(), "任务加载中，请稍候", Toast.LENGTH_SHORT).show()
            return
        }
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
        preloadMinutes = binding.etPreloadMinutes.text?.toString()?.toIntOrNull()?.coerceIn(0, 60) ?: 2
        val next = if (enabled) {
            TimeUtils.nextStart(startTime, repeatMode, customDays)
        } else null
        if (enabled && repeatMode == ScheduleTask.REPEAT_ONCE && next == null) {
            Toast.makeText(requireContext(), "仅一次任务的时间已过去，请调整开始时间", Toast.LENGTH_LONG).show()
            return
        }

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
                preloadMinutes = preloadMinutes,
                updatedAt = System.currentTimeMillis()
            )

        saving = true
        binding.btnSave.isEnabled = false
        viewModel.save(task) { _ ->
            val text = if (next != null) {
                getString(R.string.schedule_saved_fmt, TimeUtils.formatDateTime(next))
            } else {
                getString(R.string.common_save)
            }
            Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()
            dismissAllowingStateLoss()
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
