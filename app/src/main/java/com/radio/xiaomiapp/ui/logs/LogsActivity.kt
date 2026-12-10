package com.radio.xiaomiapp.ui.logs

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.databinding.ActivityLogsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 运行日志查看与导出
 * 版本：0.1.0
 */
class LogsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLogsBinding
    private val adapter = LogAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityLogsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbarLogs)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.logs_title)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.toolbarLogs.updatePadding(top = bars.top)
            binding.root.updatePadding(bottom = bars.bottom)
            insets
        }

        binding.recyclerLogs.layoutManager = LinearLayoutManager(this)
        binding.recyclerLogs.adapter = adapter

        binding.btnExport.setOnClickListener { exportLogs() }
        binding.btnClear.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage("清空所有日志？")
                .setPositiveButton(R.string.common_delete) { _, _ ->
                    AppLog.clear()
                    loadLogs()
                }
                .setNegativeButton(R.string.common_cancel, null)
                .show()
        }
        loadLogs()
    }

    override fun onResume() {
        super.onResume()
        loadLogs()
    }

    private fun loadLogs() {
        val lines = AppLog.recent()
        adapter.submit(lines.takeLast(1000))
        binding.tvLogsEmpty.visibility = if (lines.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        binding.recyclerLogs.visibility = if (lines.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        if (lines.isNotEmpty()) {
            binding.recyclerLogs.scrollToPosition(adapter.itemCount - 1)
        }
    }

    private fun exportLogs() {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { AppLog.export(this@LogsActivity) }
                val uri: Uri = FileProvider.getUriForFile(
                    this@LogsActivity,
                    "${packageName}.fileprovider",
                    file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, getString(R.string.logs_export_subject))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, getString(R.string.logs_export)))
            } catch (e: Exception) {
                AppLog.e("LogsActivity", "导出日志失败", e)
                Toast.makeText(
                    this@LogsActivity,
                    getString(R.string.logs_export_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
