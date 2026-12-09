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
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.ui.ScheduleViewModel
import java.util.Calendar

/**
 * 定时播放 Fragment
 * version: 0.0.1
 */
class ScheduleFragment : Fragment() {

    private lateinit var viewModel: ScheduleViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: ScheduleTaskAdapter
    private lateinit var emptyView: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_schedule, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel = ViewModelProvider(requireActivity())[ScheduleViewModel::class.java]

        recyclerView = view.findViewById(R.id.recycler_schedule)
        emptyView = view.findViewById(R.id.view_empty)

        setupRecyclerView()
        observeData()
    }

    private fun setupRecyclerView() {
        adapter = ScheduleTaskAdapter(
            onToggle = { task -> viewModel.toggleEnabled(task) },
            onEdit = { task -> showEditDialog(task) },
            onDelete = { task ->
                MaterialAlertDialogBuilder(requireContext())
                    .setMessage("删除定时任务 \"${task.name}\"？")
                    .setPositiveButton(getString(R.string.common_delete)) { _, _ ->
                        viewModel.deleteTask(task)
                    }
                    .setNegativeButton(getString(R.string.common_cancel), null)
                    .show()
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
    }

    private fun observeData() {
        viewModel.allTasks.observe(viewLifecycleOwner) { tasks ->
            adapter.submitList(tasks)
            emptyView.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
            recyclerView.visibility = if (tasks.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.saved.observe(viewLifecycleOwner) { id ->
            if (id != null) {
                viewModel.markSavedHandled()
            }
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

    private fun showAddDialog() {
        showEditDialog(null)
    }

    private fun showEditDialog(existingTask: ScheduleTask?) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_edit_schedule, null)
        val etName = dialogView.findViewById<EditText>(R.id.et_name)
        val spinnerSource = dialogView.findViewById<Spinner>(R.id.spinner_source)
        val spinnerDevice = dialogView.findViewById<Spinner>(R.id.spinner_device)
        val btnStartTime = dialogView.findViewById<Button>(R.id.btn_start_time)
        val btnStopTime = dialogView.findViewById<Button>(R.id.btn_stop_time)
        val spinnerRepeat = dialogView.findViewById<Spinner>(R.id.spinner_repeat)

        // 设置默认值
        val startTime = existingTask?.startTime ?: "08:00"
        val stopTime = existingTask?.stopTime ?: "08:30"

        etName.setText(existingTask?.name ?: "")
        btnStartTime.text = startTime
        btnStopTime.text = stopTime

        // 开始时间选择
        btnStartTime.setOnClickListener {
            TimePickerDialog(requireContext(), { _, hour, minute ->
                btnStartTime.text = String.format("%02d:%02d", hour, minute)
            }, 8, 0, true).show()
        }

        // 停止时间选择
        btnStopTime.setOnClickListener {
            TimePickerDialog(requireContext(), { _, hour, minute ->
                btnStopTime.text = String.format("%02d:%02d", hour, minute)
            }, 8, 30, true).show()
        }

        // 重复方式
        val repeatOptions = arrayOf(
            getString(R.string.schedule_repeat_once),
            getString(R.string.schedule_repeat_daily),
            getString(R.string.schedule_repeat_weekdays),
            getString(R.string.schedule_repeat_weekends),
            getString(R.string.schedule_repeat_custom)
        )
        spinnerRepeat.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            repeatOptions
        )
        val repeatIndex = when (existingTask?.repeatMode) {
            ScheduleTask.REPEAT_ONCE -> 0
            ScheduleTask.REPEAT_DAILY -> 1
            ScheduleTask.REPEAT_WEEKDAYS -> 2
            ScheduleTask.REPEAT_WEEKENDS -> 3
            ScheduleTask.REPEAT_CUSTOM -> 4
            else -> 1
        }
        spinnerRepeat.setSelection(repeatIndex)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (existingTask == null) getString(R.string.schedule_add) else getString(R.string.schedule_edit))
            .setView(dialogView)
            .setPositiveButton(getString(R.string.common_save)) { _, _ ->
                val name = etName.text.toString().trim().ifEmpty { "定时播放" }
                val repeatMode = when (spinnerRepeat.selectedItemPosition) {
                    0 -> ScheduleTask.REPEAT_ONCE
                    1 -> ScheduleTask.REPEAT_DAILY
                    2 -> ScheduleTask.REPEAT_WEEKDAYS
                    3 -> ScheduleTask.REPEAT_WEEKENDS
                    4 -> ScheduleTask.REPEAT_CUSTOM
                    else -> ScheduleTask.REPEAT_DAILY
                }

                // 简化：默认用第一个可用音频源和默认设备
                val task = existingTask?.copy(
                    name = name,
                    startTime = btnStartTime.text.toString(),
                    stopTime = btnStopTime.text.toString(),
                    repeatMode = repeatMode,
                    updatedAt = System.currentTimeMillis()
                ) ?: ScheduleTask(
                    name = name,
                    sourceId = 1L, // 需要从选择器获取
                    speakerId = null, // 需要从选择器获取
                    startTime = btnStartTime.text.toString(),
                    stopTime = btnStopTime.text.toString(),
                    repeatMode = repeatMode
                )

                if (existingTask == null) {
                    viewModel.insertTask(task)
                } else {
                    viewModel.updateTask(task)
                }
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_schedule, menu)
        super.onCreateOptionsMenu(menu, inflater)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_add -> {
                showAddDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    companion object {
        fun newInstance(): ScheduleFragment = ScheduleFragment()
    }
}
