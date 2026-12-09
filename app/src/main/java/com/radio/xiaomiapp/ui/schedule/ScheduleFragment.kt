package com.radio.xiaomiapp.ui.schedule

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.databinding.DialogEditScheduleBinding
import com.radio.xiaomiapp.databinding.FragmentScheduleBinding
import com.radio.xiaomiapp.ui.ScheduleViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 定时任务列表 Fragment。
 */
class ScheduleFragment : Fragment(R.layout.fragment_schedule) {

    companion object { const val TAG = "ScheduleFragment" }

    private var _binding: FragmentScheduleBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ScheduleViewModel by viewModels()
    private lateinit var adapter: ScheduleTaskAdapter

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentScheduleBinding.inflate(inflater, container, false)
        setHasOptionsMenu(true)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
        observe()
    }

    private fun setupRecyclerView() {
        adapter = ScheduleTaskAdapter(
            onToggleEnabled = { task -> viewModel.toggleEnabled(task) },
            onEdit = { task -> showEditDialog(task) },
            onDelete = { task -> showDeleteConfirm(task) }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.allTasks.collect { list ->
                    adapter.submitList(list)
                    binding.textEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                    binding.recyclerView.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }
    }

    // ========================== 菜单 ==========================

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_schedule, menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add -> { showEditDialog(null); true }
        else -> super.onOptionsItemSelected(item)
    }

    // ========================== 对话框 ==========================

    private fun showDeleteConfirm(task: ScheduleTask) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(task.name)
            .setMessage(R.string.dialog_delete_schedule_msg)
            .setPositiveButton(R.string.common_delete) { _, _ -> viewModel.deleteTask(task) }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showEditDialog(existing: ScheduleTask?) {
        val dlg = DialogEditScheduleBinding.inflate(layoutInflater)
        val task = existing ?: ScheduleTask(
            name = "", sourceId = 0, startTime = "08:00", stopTime = "09:00"
        )

        dlg.inputName.setText(task.name)
        dlg.btnStartTime.text = task.startTime
        dlg.btnStopTime.text = task.stopTime

        // 重复模式 spinner
        val modes = ScheduleTask.ALL_MODES
        dlg.spinnerRepeat.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, modes)
        dlg.spinnerRepeat.setSelection(modes.indexOf(task.repeatMode).coerceAtLeast(0))

        // 时间按钮
        dlg.btnStartTime.setOnClickListener {
            pickTime { h, m -> dlg.btnStartTime.text = String.format("%02d:%02d", h, m) }
        }
        dlg.btnStopTime.setOnClickListener {
            pickTime { h, m -> dlg.btnStopTime.text = String.format("%02d:%02d", h, m) }
        }

        // Source Spinner：异步填充
        viewLifecycleOwner.lifecycleScope.launch {
            val app = com.radio.xiaomiapp.RadioApplication.getInstance(requireContext())
            app.radioSourceRepository.getAllSources().collectLatestOnce { sources ->
                if (sources.isNotEmpty()) {
                    dlg.spinnerSource.adapter = ArrayAdapter(
                        requireContext(),
                        android.R.layout.simple_spinner_dropdown_item,
                        sources.map { it.name }
                    )
                    val idx = sources.indexOfFirst { it.id == task.sourceId }
                    if (idx >= 0) dlg.spinnerSource.setSelection(idx)
                }
            }
        }

        // Device Spinner
        viewLifecycleOwner.lifecycleScope.launch {
            val app = com.radio.xiaomiapp.RadioApplication.getInstance(requireContext())
            app.speakerDeviceRepository.getAllDevices().collectLatestOnce { devices ->
                val labels = listOf(getString(R.string.player_mode_local)) +
                        devices.map { "${it.name} (${it.ipAddress})" }
                dlg.spinnerDevice.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
                val idx = if (task.speakerId == null) 0
                else devices.indexOfFirst { it.id == task.speakerId } + 1
                dlg.spinnerDevice.setSelection(idx.coerceIn(0, labels.lastIndex))
            }
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (existing == null) R.string.dialog_add_schedule_title else R.string.dialog_edit_schedule_title)
            .setView(dlg.root)
            .setPositiveButton(R.string.common_save) { _, _ ->
                val name = dlg.inputName.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(requireContext(), R.string.toast_invalid_input, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                // 获取 source 需从仓库
                viewLifecycleOwner.lifecycleScope.launch {
                    val app = com.radio.xiaomiapp.RadioApplication.getInstance(requireContext())
                    val sources = app.radioSourceRepository.getAllSourcesSync()
                    val srcIdx = dlg.spinnerSource.selectedItemPosition
                    val sourceId = if (sources.isNotEmpty() && srcIdx in sources.indices) sources[srcIdx].id else 0L

                    val devices = app.speakerDeviceRepository.getAllDevicesSync()
                    val devIdx = dlg.spinnerDevice.selectedItemPosition
                    val speakerId = if (devIdx == 0 || devices.isEmpty()) null else devices[devIdx - 1].id

                    val repeat = modes[dlg.spinnerRepeat.selectedItemPosition]
                    val saved = task.copy(
                        name = name,
                        sourceId = sourceId,
                        speakerId = speakerId,
                        startTime = dlg.btnStartTime.text.toString(),
                        stopTime = dlg.btnStopTime.text.toString(),
                        repeatMode = repeat,
                        updatedAt = System.currentTimeMillis()
                    )
                    if (existing == null) viewModel.insert(saved) else viewModel.update(saved)
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun pickTime(callback: (Int, Int) -> Unit) {
        val c = Calendar.getInstance()
        TimePickerDialog(
            requireContext(),
            { _, h, m -> callback(h, m) },
            c.get(Calendar.HOUR_OF_DAY),
            c.get(Calendar.MINUTE),
            true
        ).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

/** Flow 只取一次的辅助扩展（避免 Fragment 重建时重复 collect）。 */
private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.collectLatestOnce(action: suspend (T) -> Unit) {
    first {
        action(it)
        true
    }
}
