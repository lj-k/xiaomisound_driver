package com.radio.xiaomiapp.ui.sources

import android.os.Bundle
import android.view.MenuItem
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.network.PlaylistParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 音频源编辑Activity
 * version: 0.0.1
 */
class SourceEditActivity : AppCompatActivity() {

    private lateinit var viewModel: com.radio.xiaomiapp.ui.SourcesViewModel
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_add_source) // 复用布局
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "添加音频源"

        viewModel = ViewModelProvider(this)[com.radio.xiaomiapp.ui.SourcesViewModel::class.java]

        val etUrl: EditText = findViewById(R.id.et_url)
        val etName: EditText = findViewById(R.id.et_name)
        val etCategory: EditText = findViewById(R.id.et_category)
        val etDescription: EditText = findViewById(R.id.et_description)
        val etWebsite: EditText = findViewById(R.id.et_website)

        etUrl.setOnEditorActionListener { _, _, _ ->
            val url = etUrl.text.toString().trim()
            if (url.isNotEmpty()) {
                scope.launch {
                    // 如果是播放列表URL，尝试解析
                    if (url.endsWith(".m3u") || url.endsWith(".m3u8") || url.endsWith(".pls")) {
                        val sources = PlaylistParser.parsePlaylist(url)
                        if (sources.isNotEmpty()) {
                            viewModel.addSource(sources.first())
                            sources.drop(1).forEach { viewModel.addSource(it) }
                            runOnUiThread {
                                Toast.makeText(
                                    this@SourceEditActivity,
                                    getString(R.string.add_source_parse_success, sources.size),
                                    Toast.LENGTH_SHORT
                                ).show()
                                finish()
                            }
                        } else {
                            runOnUiThread {
                                etName.requestFocus()
                                Toast.makeText(
                                    this@SourceEditActivity,
                                    R.string.add_source_parse_failed,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
            true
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
}
