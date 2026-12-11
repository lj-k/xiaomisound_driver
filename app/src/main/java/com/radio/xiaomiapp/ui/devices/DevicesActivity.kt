package com.radio.xiaomiapp.ui.devices

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.databinding.ActivityDevicesBinding
import com.radio.xiaomiapp.discovery.SpeakerDiscovery
import com.radio.xiaomiapp.ui.PlayerViewModel
import kotlinx.coroutines.launch

/**
 * 设备管理
 * 版本：0.1.7
 */
class DevicesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDevicesBinding
    private val viewModel: PlayerViewModel by viewModels()
    private lateinit var adapter: DeviceAdapter
    private val savedIps = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityDevicesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbarDevices)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.devices_title)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Insets 加在根布局，避免压缩 Toolbar 标题
            binding.root.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        adapter = DeviceAdapter(
            onSetDefault = { device ->
                if (device.id < 0) {
                    val discovered = viewModel.discovered.value.firstOrNull { it.ip == device.ipAddress }
                    if (discovered != null) {
                        viewModel.saveDiscovered(discovered)
                        if (discovered.channels.contains(SpeakerDiscovery.Channel.MIPLAY)) {
                            Toast.makeText(
                                this,
                                "已保存小米妙播直连设备：${discovered.name}",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else if (!discovered.canCast) {
                            com.radio.xiaomiapp.core.log.AppLog.w(
                                "DevicesActivity",
                                "设备 ${discovered.name}(${discovered.ip}) 未发现 DLNA 控制地址，仅记录不可投播"
                            )
                            Toast.makeText(
                                this,
                                "已记录该设备，但未发现 DLNA 控制地址，无法由音箱播放",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            Toast.makeText(this, getString(R.string.devices_saved, device.name), Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    viewModel.setDefaultDevice(device)
                    Toast.makeText(this, "已设为默认：${device.name}", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { device -> if (device.id > 0) confirmDelete(device) }
        )
        binding.recyclerDevices.layoutManager = LinearLayoutManager(this)
        binding.recyclerDevices.adapter = adapter

        binding.btnScan.setOnClickListener {
            savedIps.clear()
            viewModel.scan()
        }
        binding.fabManual.setOnClickListener { showManualDialog() }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    kotlinx.coroutines.flow.combine(
                        viewModel.devices,
                        viewModel.discovered
                    ) { saved, discovered ->
                        val savedIps = saved.map { it.ipAddress }.toSet()
                        val unsaved = discovered
                            // 扫描到的设备全部展示，避免“扫到 3 个只显示 1 个”
                            .filter { it.ip !in savedIps }
                            .mapIndexed { index, item ->
                                com.radio.xiaomiapp.data.entity.SpeakerDevice(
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
                        saved + unsaved
                    }.collect { devices ->
                        adapter.submitList(devices)
                        val empty = devices.isEmpty()
                        binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                        binding.recyclerDevices.visibility = if (empty) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    viewModel.scanning.collect { scanning ->
                        binding.btnScan.isEnabled = !scanning
                        binding.btnScan.text = getString(if (scanning) R.string.devices_scanning else R.string.devices_scan)
                        binding.tvScanState.text = getString(
                            if (scanning) R.string.devices_scanning else R.string.devices_scan_channels
                        )
                    }
                }
                launch {
                    viewModel.discovered.collect { discovered ->
                        val xiaomi = discovered.filter { device ->
                            (device.canCast || device.channels.contains(SpeakerDiscovery.Channel.MIPLAY)) &&
                                (device.isLikelyXiaomi ||
                                    device.name.contains("小爱") ||
                                    device.name.contains("xiaomi", true) ||
                                    device.name.contains("redmi", true))
                        }
                        if (discovered.isNotEmpty()) {
                            binding.tvScanState.text = getString(R.string.devices_found_fmt, discovered.size)
                        }
                        xiaomi.filter { savedIps.add(it.ip) }.forEach { device ->
                            viewModel.saveDiscovered(device)
                        }
                    }
                }
                launch {
                    viewModel.message.collect { message ->
                        if (!message.isNullOrBlank()) {
                            Toast.makeText(this@DevicesActivity, message, Toast.LENGTH_LONG).show()
                            viewModel.consumeMessage()
                        }
                    }
                }
            }
        }
    }

    private fun showManualDialog() {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val etName = EditText(this).apply { hint = getString(R.string.devices_name) }
        val etIp = EditText(this).apply { hint = getString(R.string.devices_ip) }
        val etControl = EditText(this).apply { hint = getString(R.string.devices_control_url) }
        container.addView(etName)
        container.addView(etIp)
        container.addView(etControl)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.devices_add_manual)
            .setView(container)
            .setPositiveButton(R.string.common_save) { _, _ ->
                val ip = etIp.text.toString().trim()
                if (!ip.matches(Regex("^(\\d{1,3}\\.){3}\\d{1,3}$"))) {
                    Toast.makeText(this, "请输入有效的 IP 地址", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (etControl.text.isNullOrBlank()) {
                    Toast.makeText(this, "未填写 DLNA 控制地址，该设备仅能被记录，无法在音箱播放", Toast.LENGTH_LONG).show()
                }
                viewModel.addManualDevice(
                    etName.text.toString(),
                    ip,
                    etControl.text.toString()
                )
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun confirmDelete(device: com.radio.xiaomiapp.data.entity.SpeakerDevice) {
        MaterialAlertDialogBuilder(this)
            .setMessage("删除设备“${device.name}”？")
            .setPositiveButton(R.string.common_delete) { _, _ -> viewModel.deleteDevice(device) }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        viewModel.cancelScan()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
