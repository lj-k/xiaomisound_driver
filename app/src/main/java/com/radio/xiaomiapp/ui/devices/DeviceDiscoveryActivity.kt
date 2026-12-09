package com.radio.xiaomiapp.ui.devices

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.DeviceDiscoveryManager
import com.radio.xiaomiapp.discovery.DiscoveredDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 设备发现Activity
 * version: 0.0.1
 */
class DeviceDiscoveryActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var discoveredList = mutableListOf<DiscoveredDevice>()
    private var discoveryRunning = false

    private lateinit var manager: DeviceDiscoveryManager
    private lateinit var recyclerView: RecyclerView
    private lateinit var statusView: View
    private lateinit var emptyView: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main) // 复用占位
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.devices_title)

        manager = DeviceDiscoveryManager(this)

        statusView = View(this)
        emptyView = View(this)

        startDiscovery()
    }

    private fun startDiscovery() {
        if (discoveryRunning) return
        discoveryRunning = true
        discoveredList.clear()

        launch {
            manager.discoverXiaomiSpeakers().collect { device ->
                if (discoveredList.none { it.ipAddress == device.ipAddress }) {
                    discoveredList.add(device)
                    runOnUiThread {
                        Toast.makeText(
                            this@DeviceDiscoveryActivity,
                            "发现设备: ${device.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        // 30秒后停止扫描
        Handler(Looper.getMainLooper()).postDelayed({
            discoveryRunning = false
        }, 30000)
    }

    private fun launch(block: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) {
            block()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
