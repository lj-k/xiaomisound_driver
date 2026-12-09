package com.radio.xiaomiapp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.scheduler.ScheduleScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 定时任务 ViewModel
 * version: 0.0.1
 */
class ScheduleViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RadioApplication
    private val repository = app.scheduleTaskRepository
    private val scheduler = ScheduleScheduler(application)

    val allTasks = repository.getAllTasks()
    val enabledTasks = repository.getEnabledTasks()

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val _saved = MutableLiveData<Long?>()
    val saved: LiveData<Long?> = _saved

    fun insertTask(task: ScheduleTask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val id = repository.insert(task)
                scheduler.scheduleTask(task.copy(id = id))
                _saved.postValue(id)
            } catch (e: Exception) {
                _error.postValue(e.message)
            }
        }
    }

    fun updateTask(task: ScheduleTask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.update(task)
                if (task.isEnabled) {
                    scheduler.scheduleTask(task)
                } else {
                    scheduler.cancelTask(task)
                }
                _saved.postValue(task.id)
            } catch (e: Exception) {
                _error.postValue(e.message)
            }
        }
    }

    fun deleteTask(task: ScheduleTask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                scheduler.cancelTask(task)
                repository.delete(task)
            } catch (e: Exception) {
                _error.postValue(e.message)
            }
        }
    }

    fun toggleEnabled(task: ScheduleTask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val newState = !task.isEnabled
                repository.setEnabled(task.id, newState)
                if (newState) {
                    scheduler.scheduleTask(task.copy(isEnabled = true))
                } else {
                    scheduler.cancelTask(task)
                }
            } catch (e: Exception) {
                _error.postValue(e.message)
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun markSavedHandled() {
        _saved.value = null
    }
}
