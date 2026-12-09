package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.scheduler.ScheduleScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 定时任务 ViewModel —— 桥接 Room 和 AlarmManager 调度器。
 */
class ScheduleViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = RadioApplication.getInstance(app).scheduleTaskRepository
    private val scheduler: ScheduleScheduler = RadioApplication.getInstance(app).scheduleScheduler

    val allTasks: StateFlow<List<ScheduleTask>> = repo.getAllTasks()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun getById(id: Long, block: (ScheduleTask?) -> Unit) {
        viewModelScope.launch { block(repo.getById(id)) }
    }

    fun insert(task: ScheduleTask) {
        viewModelScope.launch {
            val id = repo.upsert(task)
            val saved = task.copy(id = id)
            scheduler.scheduleTask(saved)
        }
    }

    fun update(task: ScheduleTask) {
        viewModelScope.launch {
            repo.update(task)
            scheduler.scheduleTask(task)
        }
    }

    fun deleteTask(task: ScheduleTask) {
        viewModelScope.launch {
            repo.delete(task)
            scheduler.cancelTask(task.id)
        }
    }

    fun toggleEnabled(task: ScheduleTask) {
        viewModelScope.launch {
            repo.setEnabled(task.id, !task.isEnabled)
            scheduler.scheduleTask(task.copy(isEnabled = !task.isEnabled))
        }
    }
}
