package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 定时任务 ViewModel
 * 版本：0.1.0
 */
class ScheduleViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val repository = app.scheduleRepository
    private val scheduler = app.scheduleScheduler

    val tasks: StateFlow<List<ScheduleTask>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val stations: StateFlow<List<RadioStation>> = app.stationRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val devices: StateFlow<List<SpeakerDevice>> = app.speakerRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val defaultDevice: StateFlow<SpeakerDevice?> = app.speakerRepository.observeDefault()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeMessage() {
        _message.value = null
    }

    fun save(task: ScheduleTask, onSaved: (Long) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (task.id == 0L) {
                    val id = repository.insert(task)
                    val saved = task.copy(id = id)
                    if (saved.isEnabled) scheduler.schedule(saved) else scheduler.cancel(saved)
                    withContext(Dispatchers.Main) { onSaved(id) }
                    AppLog.i("ScheduleViewModel", "新增定时任务 $id ${task.name}")
                } else {
                    repository.update(task)
                    if (task.isEnabled) scheduler.schedule(task) else scheduler.cancel(task)
                    withContext(Dispatchers.Main) { onSaved(task.id) }
                    AppLog.i("ScheduleViewModel", "更新定时任务 ${task.id} ${task.name}")
                }
            } catch (e: Exception) {
                AppLog.e("ScheduleViewModel", "保存定时任务失败", e)
                _message.value = "保存失败：${e.message}"
            }
        }
    }

    fun delete(task: ScheduleTask) {
        viewModelScope.launch(Dispatchers.IO) {
            scheduler.cancel(task)
            repository.delete(task)
            _message.value = "已删除 ${task.name}"
        }
    }

    fun toggle(task: ScheduleTask, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setEnabled(task.id, enabled)
            if (enabled) scheduler.schedule(task.copy(isEnabled = true)) else scheduler.cancel(task)
        }
    }
}
