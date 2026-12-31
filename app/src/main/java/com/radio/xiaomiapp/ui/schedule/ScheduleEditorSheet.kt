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
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.player.OutputSelectionStore
import com.radio.xiaomiapp.databinding.SheetScheduleEditBinding
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.scheduler.ScheduleBackupPolicy
import com.radio.xiaomiapp.ui.ScheduleViewModel
import com.radio.xiaomiapp.ui.widgets.OutputPicker
import kotlinx.coroutines.launch

/**
 * 定时任务新增/编辑
 * 0.3.0：支持多输出设备与每设备声道选择。
 * 0.4.0：支持设置音量渐进秒数。
 * 0.4.11：支持设置备用输出（主输出全部连不上时自动改用）。
 * 版本：0.4.11
 */
class ScheduleEditorSheet : DialogFragment() {

    companion object {
        private const val ARG_TASK_ID = "task_id"
        private const val ARG_STATION_ID = "station_id"
        private const val ARG_OUTPUTS = "outputs_spec"

        private const val KEY_DRAFT = "draft"
        private const val KEY_STATION_ID = "d_station_id"
        private const val KEY_STATION_NAME = "d_station_name"
        private const val KEY_OUTPUTS = "d_outputs"
        private const val KEY_BACKUP_OUTPUTS = "d_backup_outputs"
        private const val KEY_START = "d_start"
        private const val KEY_STOP = "d_stop"
        private const val KEY_REPEAT = "d_repeat"
        private const val KEY_DAYS = "d_days"
        private const val KEY_USER_DEVICE = "d_user_device"
        private const val KEY_NAME = "d_name"
        private const val KEY_ENABLED = "d_enabled"
        private const val KEY_VOLUME = "d_volume"
        private const val KEY_PRELOAD = "d_preload"
        private const val KEY_FADE = "d_fade"

        fun newInstance(taskId: Long, stationId: Long, outputsSpec: String?): ScheduleEditorSheet =
            ScheduleEditorSheet().apply {
                arguments = Bundle().apply {
                    putLong(ARG_TASK_ID, taskId)
                    putLong(ARG_STATION_ID, stationId)
                    putString(ARG_OUTPUTS, outputsSpec)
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
    private var outputs: List<OutputTarget> = emptyList()
    /** 备用输出：空表示不使用 */
    private var backupOutputs: List<OutputTarget> = emptyList()
    private var repeatMode = ScheduleTask.REPEAT_DAILY
    private var startTime = "08:00"
    private var stopTime = "08:30"
    private var preloadMinutes = 2
    private var fadeInSeconds = 0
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
            updateBackupLabel()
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
                viewModel.devices.collect {
                    updateDeviceLabel()
                    updateBackupLabel()
                }
            }
        }
        // 新建任务未指定设备时，优先沿用现场输出，其次回退默认设备（不覆盖用户手选）
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.defaultDevice.collect { device ->
                    if (taskId == 0L && !userChoseDevice && outputs.isEmpty()) {
                        val live = OutputSelectionStore.outputs(requireContext())
                        if (live.isNotEmpty()) {
                            outputs = live
                            updateDeviceLabel()
                        } else if (device != null && (device.canCast || device.supportsMiPlay)) {
                            outputs = listOf(OutputTarget(device.id))
                            updateDeviceLabel()
                        }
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
        outState.putString(KEY_OUTPUTS, OutputTarget.encode(outputs))
        outState.putString(KEY_BACKUP_OUTPUTS, OutputTarget.encode(backupOutputs))
        outState.putString(KEY_START, startTime)
        outState.putString(KEY_STOP, stopTime)
        outState.putString(KEY_REPEAT, repeatMode)
        outState.putInt(KEY_DAYS, customDays)
        outState.putBoolean(KEY_USER_DEVICE, userChoseDevice)
        outState.putString(KEY_NAME, binding.etName.text?.toString().orEmpty())
        outState.putBoolean(KEY_ENABLED, binding.switchEnabled.isChecked)
        outState.putInt(KEY_VOLUME, binding.seekVolume.progress)
        outState.putInt(KEY_PRELOAD, binding.etPreloadMinutes.text?.toString()?.toIntOrNull() ?: preloadMinutes)
        outState.putInt(KEY_FADE, binding.etFadeInSeconds.text?.toString()?.toIntOrNull() ?: fadeInSeconds)
    }

    private fun restoreDraft(saved: Bundle?): Boolean {
        if (saved == null || !saved.getBoolean(KEY_DRAFT, false)) return false
        stationId = saved.getLong(KEY_STATION_ID, -1)
        stationName = saved.getString(KEY_STATION_NAME).orEmpty()
        outputs = OutputTarget.decode(saved.getString(KEY_OUTPUTS))
        backupOutputs = OutputTarget.decode(saved.getString(KEY_BACKUP_OUTPUTS))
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
        fadeInSeconds = saved.getInt(KEY_FADE, 0)
        binding.etFadeInSeconds.setText(fadeInSeconds.toString())
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        selectRepeat(repeatMode)
        applyChips(customDays)
        updateStationLabel()
        updateDeviceLabel()
        updateBackupLabel()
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
        val argOutputs = OutputTarget.decode(arguments?.getString(ARG_OUTPUTS))
        val liveSelection = OutputSelectionStore.outputs(requireContext())
        outputs = when {
            argOutputs.isNotEmpty() -> argOutputs
            // 新建任务默认沿用现场输出，避免任务与手动播放各用一套设备
            liveSelection.isNotEmpty() -> liveSelection
            state.stationId == stationId && state.outputs.isNotEmpty() ->
                state.outputs.map {
                    OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
                }
            state.stationId == stationId && state.deviceId > 0 -> OutputTarget.single(state.deviceId)
            else -> emptyList()
        }
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        binding.etPreloadMinutes.setText(preloadMinutes.toString())
        fadeInSeconds = 0
        binding.etFadeInSeconds.setText("0")
        binding.seekVolume.progress = state.volume
        // 新建任务默认不启用备用输出
        backupOutputs = emptyList()
    }

    private fun applyTask(task: ScheduleTask) {
        editingTask = task
        binding.etName.setText(task.name)
        stationId = task.sourceId
        outputs = task.outputTargets()
        startTime = task.startTime
        stopTime = task.stopTime
        repeatMode = task.repeatMode
        customDays = task.customDays
        binding.btnStartTime.text = startTime
        binding.btnStopTime.text = stopTime
        preloadMinutes = task.preloadMinutes
        binding.etPreloadMinutes.setText(preloadMinutes.toString())
        fadeInSeconds = task.fadeInSeconds
        binding.etFadeInSeconds.setText(fadeInSeconds.toString())
        binding.switchEnabled.isChecked = task.isEnabled
        binding.seekVolume.progress = task.volume
        backupOutputs = task.backupOutputTargets()
        selectRepeat(repeatMode)
        applyChips(customDays)
        updateStationLabel()
        updateDeviceLabel()
        updateBackupLabel()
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
        binding.btnBackupDevice.setOnClickListener { pickBackup() }
        binding.btnStartTime.setOnClickListener { pickTime(true) }
        binding.btnStopTime.setOnClickListener { pickTime(false) }
        binding.btnSave.setOnClickListener { save() }
        binding.btnCancel.setOnClickListener { dismissAllowingStateLoss() }
    }

    private fun pickStation() {
        StationPickerDialog().show(parentFragmentManager, "station_picker")
    }

    private fun pickDevice() {
        userChoseDevice = true
        OutputPicker.show(
            requireContext(),
            viewModel.devices.value,
            outputs
        ) { selected ->
            outputs = selected
            updateDeviceLabel()
        }
    }

    /** 备用输出：允许留空（选择器提供“不使用备用”） */
    private fun pickBackup() {
        OutputPicker.show(
            requireContext(),
            viewModel.devices.value,
            backupOutputs,
            allowEmpty = true
        ) { selected ->
            backupOutputs = selected
            updateBackupLabel()
        }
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
        val deviceMap = viewModel.devices.value.associateBy { it.id }
        val names = if (outputs.isEmpty()) {
            listOf(getString(R.string.schedule_local))
        } else {
            outputs.map { target ->
                target.deviceId?.let { deviceMap[it]?.name ?: "设备#$it" }
                    ?: target.localRoute.label
            }
        }
        binding.btnDevice.text = "${getString(R.string.schedule_device)}：${names.joinToString(" + ")}"
    }

    private fun updateBackupLabel() {
        val deviceMap = viewModel.devices.value.associateBy { it.id }
        val names = backupOutputs.map { target ->
            target.deviceId?.let { deviceMap[it]?.name ?: "设备#$it" } ?: target.localRoute.label
        }
        binding.btnBackupDevice.text = if (names.isEmpty()) {
            getString(R.string.schedule_backup_none)
        } else {
            "${getString(R.string.schedule_backup_device)}：${names.joinToString(" + ")}"
        }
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
        // 备用输出不能与主输出完全相同（留空视为合法，部分重叠允许保存，运行期剔除重叠项）
        val normalizedOutputs = outputs.ifEmpty { OutputTarget.single(null) }
        val normalizedBackup = backupOutputs.distinctBy { it.key() }.take(OutputTarget.MAX_OUTPUTS)
        if (!ScheduleBackupPolicy.hasUsableBackup(normalizedBackup, normalizedOutputs)) {
            Toast.makeText(requireContext(), R.string.schedule_backup_same, Toast.LENGTH_LONG).show()
            return
        }
        val name = binding.etName.text?.toString()?.trim().orEmpty()
            .ifBlank { "${stationName.ifBlank { "定时" }} 定时播放" }
        val enabled = binding.switchEnabled.isChecked
        val volume = binding.seekVolume.progress
        preloadMinutes = binding.etPreloadMinutes.text?.toString()?.toIntOrNull()?.coerceIn(0, 60) ?: 2
        fadeInSeconds = binding.etFadeInSeconds.text?.toString()?.toIntOrNull()?.coerceIn(0, 300) ?: 0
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
                speakerId = normalizedOutputs.firstOrNull { it.deviceId != null }?.deviceId,
                outputsSpec = OutputTarget.encode(normalizedOutputs),
                backupOutputsSpec = OutputTarget.encode(normalizedBackup).ifBlank { null },
                startTime = startTime,
                stopTime = stopTime,
                repeatMode = repeatMode,
                customDays = customDays,
                isEnabled = enabled,
                volume = volume,
                preloadMinutes = preloadMinutes,
                fadeInSeconds = fadeInSeconds,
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
