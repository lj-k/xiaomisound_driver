package com.radio.xiaomiapp.ui.output

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.databinding.FragmentOutputBinding
import com.radio.xiaomiapp.discovery.SpeakerDiscovery
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.player.OutputSelectionRules
import com.radio.xiaomiapp.player.PlaybackSettings
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.PlayerViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 输出标签页：本机/小米/DLNA/蓝牙分组、矩阵选择、扫描与设备管理。
 * 版本：0.01
 */
class OutputFragment : Fragment() {

    private var _binding: FragmentOutputBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: PlayerViewModel
    private lateinit var adapter: OutputAdapter

    private val selectedKeys = LinkedHashSet<Any>()
    private val channels = mutableMapOf<Any, ChannelMode>()
    private var savedDevices: List<SpeakerDevice> = emptyList()
    private var discoveredDevices: List<SpeakerDiscovery.DiscoveredSpeaker> = emptyList()
    /** 已载入界面的选择，用于检测现场输出是否被定时任务或播放页替换 */
    private var appliedSpec: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOutputBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[PlayerViewModel::class.java]
        adapter = OutputAdapter(
            onToggle = { item, checked -> toggle(item, checked) },
            onChannel = { item, mode -> changeChannel(item, mode) },
            onMore = { item -> showDetails(item) }
        )
        binding.recyclerOutput.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerOutput.adapter = adapter

        binding.btnScan.setOnClickListener { viewModel.scan() }
        binding.btnManual.setOnClickListener { showManualDialog() }
        binding.btnSystemMiplay.setOnClickListener { openSystemMiPlay() }
        binding.btnBluetoothSettings.setOnClickListener { openBluetoothSettings() }

        binding.switchMatrix.isChecked = PlaybackSettings.isMatrixEnabled(requireContext())
        binding.switchMatrix.setOnCheckedChangeListener { _, checked -> onMatrixToggled(checked) }

        // 与播放页使用同一条展示规则：现场选择优先，保证两页一致
        val state = PlayerStateHolder.state.value
        val sessionTargets = state.outputs.map {
            OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
        }
        loadSelection(
            OutputSelectionRules.displayOutputs(sessionTargets, viewModel.selection.value)
                .ifEmpty { OutputTarget.single(null) }
        )
        observe()
        rebuild()
    }

    override fun onResume() {
        super.onResume()
        syncFromSources()
    }

    /** 播放页或定时任务改了输出后，回到本页与当前页都立即同步 */
    private fun syncFromSources() {
        if (!isAdded || _binding == null) return
        val state = PlayerStateHolder.state.value
        val sessionTargets = state.outputs.map {
            OutputTarget(it.deviceId.takeIf { id -> id > 0 }, it.channels, it.localRoute)
        }
        val shown = OutputSelectionRules.displayOutputs(sessionTargets, viewModel.selection.value)
        if (shown.isEmpty()) return
        val spec = OutputTarget.encode(shown)
        if (spec == appliedSpec) {
            updateSummary()
            return
        }
        loadSelection(shown)
        rebuild()
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(viewModel.devices, viewModel.discovered) { saved, discovered ->
                        saved to discovered
                    }.collect { (saved, discovered) ->
                        savedDevices = saved
                        discoveredDevices = discovered
                        rebuild()
                    }
                }
                launch {
                    viewModel.scanning.collect { scanning ->
                        binding.btnScan.isEnabled = !scanning
                        binding.btnScan.text = getString(
                            if (scanning) R.string.output_scanning else R.string.output_scan
                        )
                        binding.tvScanState.text = getString(
                            if (scanning) R.string.output_scan_hint else R.string.output_scan_hint
                        )
                    }
                }
                launch {
                    viewModel.message.collect { message ->
                        if (!message.isNullOrBlank() && isAdded) {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                            viewModel.consumeMessage()
                        }
                    }
                }
                launch {
                    PlayerStateHolder.state.collect {
                        syncFromSources()
                    }
                }
                launch {
                    viewModel.selection.collect {
                        syncFromSources()
                    }
                }
            }
        }
    }

    private fun loadSelection(targets: List<OutputTarget>) {
        selectedKeys.clear()
        channels.clear()
        targets.forEach { target ->
            val key = target.key()
            selectedKeys += key
            channels[key] = target.channels
        }
        appliedSpec = OutputTarget.encode(targets)
    }

    private fun rebuild() {
        val items = mutableListOf<OutputItem>()
        items += OutputItem.Header(getString(R.string.output_section_local))
        items += OutputItem.Local(
            LocalRoute.SPEAKER,
            selectedKeys.contains(LocalRoute.SPEAKER),
            channels[LocalRoute.SPEAKER] ?: ChannelMode.STEREO
        )
        items += OutputItem.Local(
            LocalRoute.EARPIECE,
            selectedKeys.contains(LocalRoute.EARPIECE),
            channels[LocalRoute.EARPIECE] ?: ChannelMode.STEREO
        )

        items += OutputItem.Header(getString(R.string.output_section_bluetooth))
        items += OutputItem.Local(
            LocalRoute.BLUETOOTH,
            selectedKeys.contains(LocalRoute.BLUETOOTH),
            channels[LocalRoute.BLUETOOTH] ?: ChannelMode.STEREO
        )

        val savedIps = savedDevices.map { it.ipAddress }.toSet()
        val unsaved = discoveredDevices
            .filter { it.ip !in savedIps }
            .mapIndexed { index, item ->
                SpeakerDevice(
                    id = -(index + 1).toLong(),
                    name = item.name,
                    model = item.model,
                    ipAddress = item.ip,
                    dlnaControlUrl = item.avTransportUrl,
                    dlnaRenderingControlUrl = item.renderingControlUrl,
                    capabilities = item.channels.joinToString(",") { c -> c.name.lowercase() },
                    isOnline = true,
                    discoveredBy = "scan"
                )
            }
        val all = savedDevices + unsaved
        fun addGroup(titleRes: Int, list: List<SpeakerDevice>) {
            if (list.isEmpty()) return
            items += OutputItem.Header(getString(titleRes))
            list.forEach { device ->
                val key = if (device.id > 0) device.id else "discovered:${device.ipAddress}"
                items += OutputItem.Device(
                    device = device,
                    discovered = device.id < 0,
                    selected = selectedKeys.contains(key),
                    channel = channels[key] ?: ChannelMode.STEREO
                )
            }
        }
        addGroup(R.string.output_section_xiaomi, all.filter { isXiaomi(it) })
        addGroup(R.string.output_section_dlna, all.filter { !isXiaomi(it) && it.canCast })
        addGroup(R.string.output_section_other, all.filter { !isXiaomi(it) && !it.canCast })

        adapter.submitList(items)
        // 本机输出始终存在，空态文案仅作为顶部提示，不遮挡列表
        binding.tvEmpty.visibility = View.GONE
        updateSummary()
    }

    private fun isXiaomi(device: SpeakerDevice): Boolean {
        if (device.supportsMiPlay) return true
        val caps = device.capabilities.orEmpty()
        if (caps.contains("miio", true) || caps.contains("miot", true)) return true
        val name = device.name
        return name.contains("小爱") || name.contains("xiaomi", true) || name.contains("redmi", true)
    }

    /** 矩阵开关：关闭后只保留一个输出，播放侧也按单设备直出 */
    private fun onMatrixToggled(enabled: Boolean) {
        PlaybackSettings.setMatrixEnabled(requireContext(), enabled)
        AppLog.i(
            "OutputFragment",
            "矩阵播放已${if (enabled) "开启" else "关闭（单设备直出，失败回退手机扬声器）"}"
        )
        if (!enabled && selectedKeys.size > 1) {
            val keep = selectedKeys.first()
            selectedKeys.clear()
            selectedKeys += keep
            Toast.makeText(requireContext(), getString(R.string.output_matrix_off), Toast.LENGTH_LONG)
                .show()
            applySelection()
            return
        }
        rebuild()
    }

    private fun toggle(item: OutputItem, checked: Boolean) {
        val key = item.key()
        if (checked) {
            if (item is OutputItem.Local) {
                selectedKeys.removeAll(
                    setOf(LocalRoute.SPEAKER, LocalRoute.EARPIECE, LocalRoute.BLUETOOTH)
                )
            }
            // 单设备模式：选中新设备即替换旧选择
            if (!PlaybackSettings.isMatrixEnabled(requireContext())) selectedKeys.clear()
            selectedKeys += key
        } else {
            if (selectedKeys.size <= 1 && selectedKeys.contains(key)) {
                Toast.makeText(requireContext(), "请至少保留一个输出设备", Toast.LENGTH_SHORT).show()
                rebuild()
                return
            }
            selectedKeys -= key
        }
        channels.putIfAbsent(key, ChannelMode.STEREO)
        applySelection()
    }

    private fun changeChannel(item: OutputItem, mode: ChannelMode) {
        val key = item.key()
        if (channels[key] == mode) return
        channels[key] = mode
        if (selectedKeys.contains(key)) applySelection() else rebuild()
    }

    private fun applySelection() {
        val targets = selectedKeys.mapNotNull { key ->
            when {
                key is LocalRoute -> OutputTarget(null, channels[key] ?: ChannelMode.STEREO, key)
                key is Long && key > 0 -> OutputTarget(key, channels[key] ?: ChannelMode.STEREO)
                else -> null
            }
        }
        if (targets.isEmpty()) {
            Toast.makeText(requireContext(), "请至少选择一个输出设备", Toast.LENGTH_SHORT).show()
            return
        }
        viewModel.applyOutputs(targets)
        appliedSpec = OutputTarget.encode(targets)
        rebuild()
    }

    private fun updateSummary() {
        val count = selectedKeys.size
        val station = PlayerStateHolder.state.value.stationName
        binding.tvSummary.text = if (station.isBlank()) {
            getString(R.string.output_selected_fmt, count)
        } else {
            "${getString(R.string.output_selected_fmt, count)} · $station"
        }
    }

    private fun showDetails(item: OutputItem) {
        when (item) {
            is OutputItem.Local -> {
                Toast.makeText(requireContext(), item.route.label, Toast.LENGTH_SHORT).show()
            }
            is OutputItem.Device -> showDeviceDialog(item)
            is OutputItem.Header -> Unit
        }
    }

    private fun showDeviceDialog(item: OutputItem.Device) {
        val device = item.device
        val message = buildString {
            append("IP：").append(device.ipAddress).append('\n')
            device.model?.takeIf { it.isNotBlank() }?.let { append("型号：").append(it).append('\n') }
            append("能力：").append(device.capabilities.orEmpty().ifBlank { "未知" }).append('\n')
            append("状态：").append(if (device.isOnline) "在线" else "离线").append('\n')
            append("来源：").append(device.discoveredBy).append('\n')
            if (device.isDefault) append("默认设备：是\n")
            device.note?.takeIf { it.isNotBlank() }?.let { append("备注：").append(it).append('\n') }
        }
        if (item.discovered) {
            val container = android.widget.LinearLayout(requireContext()).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(48, 8, 48, 0)
            }
            container.addView(android.widget.TextView(requireContext()).apply {
                text = message
                setTextIsSelectable(true)
            })
            val noteInput = EditText(requireContext()).apply {
                hint = getString(R.string.output_note_optional)
                setPadding(0, 24, 0, 0)
            }
            container.addView(noteInput)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(device.name)
                .setView(container)
                .setPositiveButton(R.string.output_save_device) { _, _ ->
                    val discovered = discoveredDevices.firstOrNull { it.ip == device.ipAddress }
                    if (discovered != null) {
                        viewModel.saveDiscovered(discovered, noteInput.text?.toString())
                    }
                }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(device.name)
            .setMessage(message)
            .setItems(
                arrayOf(
                    getString(R.string.output_edit_note),
                    getString(R.string.devices_set_default),
                    getString(R.string.common_delete),
                    getString(R.string.common_cancel)
                )
            ) { _, which ->
                when (which) {
                    0 -> editNote(device)
                    1 -> viewModel.setDefaultDevice(device)
                    2 -> confirmDelete(device)
                    else -> Unit
                }
            }
            .show()
    }

    private fun editNote(device: SpeakerDevice) {
        val input = EditText(requireContext()).apply {
            setText(device.note.orEmpty())
            hint = getString(R.string.output_note)
            setPadding(24, 12, 24, 0)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("${device.name} · ${getString(R.string.output_edit_note)}")
            .setView(input)
            .setPositiveButton(R.string.common_save) { _, _ ->
                viewModel.updateDeviceNote(device, input.text?.toString())
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun confirmDelete(device: SpeakerDevice) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage("删除设备“${device.name}”？")
            .setPositiveButton(R.string.common_delete) { _, _ ->
                val wasSelected = selectedKeys.remove(device.id)
                channels.remove(device.id)
                viewModel.deleteDevice(device)
                if (wasSelected) {
                    if (selectedKeys.isEmpty()) selectedKeys += LocalRoute.SPEAKER
                    applySelection()
                } else {
                    rebuild()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showManualDialog() {
        val container = android.widget.LinearLayout(requireContext()).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(40, 12, 40, 0)
        }
        val name = EditText(requireContext()).apply { hint = getString(R.string.devices_name) }
        val ip = EditText(requireContext()).apply { hint = getString(R.string.devices_ip) }
        val control = EditText(requireContext()).apply { hint = getString(R.string.devices_control_url) }
        container.addView(name)
        container.addView(ip)
        container.addView(control)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.devices_add_manual)
            .setView(container)
            .setPositiveButton(R.string.common_save) { _, _ ->
                val address = ip.text.toString().trim()
                if (!address.matches(Regex("^(\\d{1,3}\\.){3}\\d{1,3}$"))) {
                    Toast.makeText(requireContext(), "请输入有效的 IP 地址", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewModel.addManualDevice(name.text.toString(), address, control.text.toString())
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun openSystemMiPlay() {
        when (val result = viewModel.openMiPlayPicker()) {
            is com.radio.xiaomiapp.casting.SystemMiPlayController.Result.Success ->
                Toast.makeText(requireContext(), "已打开系统小米妙播设备选择", Toast.LENGTH_SHORT).show()
            is com.radio.xiaomiapp.casting.SystemMiPlayController.Result.NoPermission ->
                showMiPlayHelp(
                    "系统妙播服务可用，但没有向本应用开放投送权限。",
                    "请先播放电台，再下拉控制中心选择“小米妙播”，或点通知栏媒体卡片的输出按钮选择音箱。"
                )
            is com.radio.xiaomiapp.casting.SystemMiPlayController.Result.Unsupported ->
                showMiPlayHelp("当前系统没有提供小米妙播服务。", "可改用蓝牙：在系统蓝牙设置中配对音箱后，本应用播放会自动走蓝牙。")
            is com.radio.xiaomiapp.casting.SystemMiPlayController.Result.Error ->
                showMiPlayHelp("打开妙播选择器失败：${result.message}", "可改用控制中心妙播或蓝牙。")
        }
    }

    private fun showMiPlayHelp(title: String, message: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("系统小米妙播")
            .setMessage("$title\n\n$message")
            .setPositiveButton(R.string.common_ok, null)
            .show()
    }

    private fun openBluetoothSettings() {
        if (viewModel.openBluetoothSettings()) {
            Toast.makeText(
                requireContext(),
                "请在系统蓝牙设置中连接音箱；连接后选择“蓝牙输出”即可",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(requireContext(), "无法打开蓝牙设置", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
