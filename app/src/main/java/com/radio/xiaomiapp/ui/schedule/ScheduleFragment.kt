package com.radio.xiaomiapp.ui.schedule

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.databinding.FragmentScheduleBinding
import com.radio.xiaomiapp.ui.ScheduleViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 定时任务列表页
 * 版本：0.1.2
 */
class ScheduleFragment : Fragment() {

    private var _binding: FragmentScheduleBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ScheduleViewModel
    private lateinit var adapter: ScheduleCardAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentScheduleBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[ScheduleViewModel::class.java]

        adapter = ScheduleCardAdapter(
            onToggle = { item, enabled -> viewModel.toggle(item.task, enabled) },
            onEdit = { item -> openEditorById(item.task.id) },
            onDelete = { item -> confirmDelete(item) }
        )
        binding.recyclerSchedule.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerSchedule.adapter = adapter
        binding.fabAddTask.setOnClickListener { openEditor(null, null) }

        val scheduler = (requireActivity().application as RadioApplication).scheduleScheduler
        binding.tvAlarmTip.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                            .setData(Uri.parse("package:${requireContext().packageName}"))
                    )
                }
            }
        }

        observe()
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置授权返回后即时刷新提示
        updateAlarmTip()
    }

    private fun updateAlarmTip() {
        if (_binding == null) return
        val scheduler = (requireActivity().application as RadioApplication).scheduleScheduler
        binding.tvAlarmTip.visibility = if (scheduler.canScheduleExact()) View.GONE else View.VISIBLE
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.tasks,
                        viewModel.stations,
                        viewModel.devices
                    ) { tasks, stations, devices ->
                        val stationMap = stations.associateBy { it.id }
                        val deviceMap = devices.associateBy { it.id }
                        tasks.map { task ->
                            val next = if (task.isEnabled) {
                                TimeUtils.nextStart(task.startTime, task.repeatMode, task.customDays)
                            } else null
                            ScheduleItem(
                                task = task,
                                stationName = stationMap[task.sourceId]?.name,
                                deviceName = task.speakerId?.let { deviceMap[it]?.name }
                                    ?: getString(R.string.schedule_local),
                                nextTriggerAt = next,
                                lastResult = buildLastResult(task)
                            )
                        }
                    }.collect { items ->
                        adapter.submitList(items)
                        val empty = items.isEmpty()
                        binding.viewEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                        binding.recyclerSchedule.visibility = if (empty) View.GONE else View.VISIBLE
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

    private fun buildLastResult(task: com.radio.xiaomiapp.data.entity.ScheduleTask): String {
        val result = task.lastResult ?: getString(R.string.schedule_result_none)
        return if (task.lastRunAt != null) {
            "$result（${TimeUtils.formatDateTime(task.lastRunAt)}）"
        } else {
            result
        }
    }

    fun openEditor(stationId: Long?, deviceId: Long?) {
        if (!isAdded) return
        // 避免小组件重复点击叠加多个编辑弹窗
        if (parentFragmentManager.findFragmentByTag("schedule_editor") != null) return
        ScheduleEditorSheet.newInstance(taskId = 0, stationId = stationId ?: -1, deviceId = deviceId ?: -1)
            .show(parentFragmentManager, "schedule_editor")
    }

    private fun openEditorById(taskId: Long) {
        if (parentFragmentManager.findFragmentByTag("schedule_editor") != null) return
        ScheduleEditorSheet.newInstance(taskId = taskId, stationId = -1, deviceId = -1)
            .show(parentFragmentManager, "schedule_editor")
    }

    private fun confirmDelete(item: ScheduleItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(getString(R.string.schedule_delete_confirm, item.task.name))
            .setPositiveButton(R.string.common_delete) { _, _ -> viewModel.delete(item.task) }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
