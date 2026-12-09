package com.radio.xiaomiapp.ui.schedule

import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.ScheduleTask

/**
 * 定时任务编辑Activity
 * version: 0.0.1
 */
class ScheduleEditActivity : AppCompatActivity() {

    private lateinit var viewModel: com.radio.xiaomiapp.ui.ScheduleViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main) // 占位
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        viewModel = ViewModelProvider(this)[com.radio.xiaomiapp.ui.ScheduleViewModel::class.java]

        val taskId = intent.getLongExtra("task_id", -1)
        if (taskId > 0) {
            supportActionBar?.title = getString(R.string.schedule_edit)
        } else {
            supportActionBar?.title = getString(R.string.schedule_add)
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
