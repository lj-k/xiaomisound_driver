package com.radio.xiaomiapp.ui.schedule

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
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
 * 0.4.5：精确闹钟已授权但未加入电池白名单时，提示用户允许后台运行，
 *        避免锁屏预缓冲被系统冻结导致定时无声。
 * 版本：0.4.5
 */
class ScheduleFragment : Fragment() {

    private enum class AlarmState { GRANTED, DENIED, UNKNOWN }

    private var _binding: FragmentScheduleBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ScheduleViewModel
    private lateinit var adapter: ScheduleCardAdapter

    private val alarmPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateAlarmTip()
        }
    }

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

        binding.tvAlarmTip.setOnClickListener {
            if (alarmState() == AlarmState.GRANTED && !isBatteryOptimizationIgnored()) {
                showBatteryOptimizationDialog()
            } else {
                showAlarmPermissionDialog()
            }
        }

        updateAlarmTip()
        observe()
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            ContextCompat.registerReceiver(
                requireContext(),
                alarmPermissionReceiver,
                IntentFilter(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    override fun onStop() {
        runCatching { requireContext().unregisterReceiver(alarmPermissionReceiver) }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置授权返回后即时刷新提示
        updateAlarmTip()
    }

    private fun alarmState(): AlarmState {
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) AlarmState.GRANTED
            else {
                val scheduler = (requireActivity().application as RadioApplication).scheduleScheduler
                if (scheduler.canScheduleExact()) AlarmState.GRANTED else AlarmState.DENIED
            }
        } catch (e: Exception) {
            AlarmState.UNKNOWN
        }
    }

    /** 区分“确实未授权”和“系统接口读取失败”，并允许手动重新检查 */
    private fun updateAlarmTip() {
        if (_binding == null) return
        when (val state = alarmState()) {
            AlarmState.GRANTED -> {
                if (isBatteryOptimizationIgnored()) {
                    binding.tvAlarmTip.visibility = View.GONE
                } else {
                    binding.tvAlarmTip.visibility = View.VISIBLE
                    binding.tvAlarmTip.text =
                        "系统可能冻结后台，锁屏预缓冲会中断导致定时无声音。点此允许后台运行"
                }
            }
            AlarmState.DENIED -> {
                binding.tvAlarmTip.visibility = View.VISIBLE
                binding.tvAlarmTip.text = "未授予精确闹钟权限，定时可能延迟。点此授权/重试"
            }
            AlarmState.UNKNOWN -> {
                binding.tvAlarmTip.visibility = View.VISIBLE
                binding.tvAlarmTip.text = "无法读取精确闹钟权限状态（系统接口异常）。点此重新检查"
            }
        }
    }

    /** 是否已加入电池优化白名单；读取失败按“已忽略”处理，避免反复打扰 */
    private fun isBatteryOptimizationIgnored(): Boolean = runCatching {
        val power = requireContext().getSystemService(Context.POWER_SERVICE) as PowerManager
        power.isIgnoringBatteryOptimizations(requireContext().packageName)
    }.getOrDefault(true)

    private fun showBatteryOptimizationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("后台运行权限")
            .setMessage(
                "定时任务在锁屏期间需要持续拉流做预缓冲。若系统限制后台，预缓冲会几乎录不到数据，" +
                    "到点播放会没有声音或一直缓冲。建议允许本应用后台运行，" +
                    "并在系统设置里把省电策略改为“无限制”、允许自启动。"
            )
            .setPositiveButton("去允许") { _, _ -> requestIgnoreBatteryOptimizations() }
            .setNeutralButton("应用详情") { _, _ -> openAppDetailsSettings() }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun requestIgnoreBatteryOptimizations() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${requireContext().packageName}"))
            )
        }.onFailure { openAppDetailsSettings() }
    }

    private fun openAppDetailsSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${requireContext().packageName}"))
            )
        }.onFailure {
            Toast.makeText(requireContext(), "无法打开系统设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAlarmPermissionDialog() {
        val state = alarmState()
        val message = when (state) {
            AlarmState.GRANTED -> "已授予精确闹钟权限，定时任务可准时触发。"
            AlarmState.DENIED -> "系统未授予“闹钟和提醒”权限，定时可能延迟或被系统限制。请到系统设置中允许后返回本页。"
            AlarmState.UNKNOWN -> "系统接口未能返回权限状态（可能是系统限制或服务异常），这不代表一定未授权。可重新检查或到系统设置确认。"
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("定时可靠性")
            .setMessage(message)
            .setPositiveButton("去系统设置") { _, _ -> openAlarmSettings() }
            .setNeutralButton("重新检查") { _, _ ->
                updateAlarmTip()
                val text = when (alarmState()) {
                    AlarmState.GRANTED -> "已授予精确闹钟权限"
                    AlarmState.DENIED -> "仍未授予精确闹钟权限"
                    AlarmState.UNKNOWN -> "仍无法读取权限状态"
                }
                Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun openAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching {
            startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:${requireContext().packageName}"))
            )
        }.onFailure {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${requireContext().packageName}")
                    )
                )
            }
        }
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
                            val outputNames = task.outputTargets().map { target ->
                                target.deviceId?.let { deviceMap[it]?.name } ?: target.localRoute.label
                            }
                            val backupNames = task.backupOutputTargets().map { target ->
                                target.deviceId?.let { deviceMap[it]?.name } ?: target.localRoute.label
                            }
                            ScheduleItem(
                                task = task,
                                stationName = stationMap[task.sourceId]?.name,
                                deviceName = outputNames.joinToString(" + "),
                                nextTriggerAt = next,
                                lastResult = buildLastResult(task),
                                backupDeviceName = backupNames.joinToString(" + ")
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

    fun openEditor(stationId: Long?, outputsSpec: String?) {
        if (!isAdded) return
        // 避免小组件重复点击叠加多个编辑弹窗
        if (parentFragmentManager.findFragmentByTag("schedule_editor") != null) return
        ScheduleEditorSheet.newInstance(
            taskId = 0,
            stationId = stationId ?: -1,
            outputsSpec = outputsSpec
        ).show(parentFragmentManager, "schedule_editor")
    }

    private fun openEditorById(taskId: Long) {
        if (parentFragmentManager.findFragmentByTag("schedule_editor") != null) return
        ScheduleEditorSheet.newInstance(taskId = taskId, stationId = -1, outputsSpec = null)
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
