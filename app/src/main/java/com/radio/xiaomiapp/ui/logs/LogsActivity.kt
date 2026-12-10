package com.radio.xiaomiapp.ui.logs

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
import com.radio.xiaomiapp.core.util.DownloadStore
import com.radio.xiaomiapp.databinding.ActivityLogsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 运行日志查看、保存到下载目录与分享
 * 版本：0.1.4
 */
class LogsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLogsBinding
    private val adapter = LogAdapter()

    private val writePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) saveLogsToDownloads() else {
                Toast.makeText(this, "需要存储权限才能保存到下载目录", Toast.LENGTH_LONG).show()
            }
        }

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
            // Insets 加在根布局，避免压缩 Toolbar 标题
            binding.root.updatePadding(top = bars.top, bottom = bars.bottom)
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
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        saveLogsToDownloads()
    }

    /** 直接保存到系统“下载/XiaomiSoundDriver”，同时保留分享入口 */
    private fun saveLogsToDownloads() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = AppLog.export(this@LogsActivity)
                    val name = "xiaomiradio-log-" +
                        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
                    val path = DownloadStore.save(this@LogsActivity, name, "text/plain") { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                    file to path
                }.getOrNull()
            }
            val file = result?.first
            val path = result?.second
            if (path != null && file != null) {
                MaterialAlertDialogBuilder(this@LogsActivity)
                    .setTitle(R.string.logs_export)
                    .setMessage("日志已保存到：\n$path")
                    .setPositiveButton("分享") { _, _ -> shareLogs(file) }
                    .setNegativeButton(R.string.common_ok, null)
                    .show()
            } else {
                Toast.makeText(
                    this@LogsActivity,
                    "保存到下载目录失败，改为分享日志",
                    Toast.LENGTH_LONG
                ).show()
                if (file != null) shareLogs(file)
            }
        }
    }

    private fun shareLogs(file: File) {
        runCatching {
            val uri: Uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.logs_export_subject))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.logs_export)))
        }.onFailure {
            AppLog.e("LogsActivity", "分享日志失败", it)
            Toast.makeText(
                this,
                getString(R.string.logs_export_failed, it.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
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
