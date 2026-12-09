package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.entity.ScheduleTask
import kotlinx.coroutines.flow.Flow

/**
 * ScheduleTask Repository
 * version: 0.0.1
 */
class ScheduleTaskRepository(private val dao: ScheduleTaskDao) {

    fun getAllTasks(): Flow<List<ScheduleTask>> = dao.getAllTasks()

    fun getEnabledTasks(): Flow<List<ScheduleTask>> = dao.getEnabledTasks()

    suspend fun getEnabledTasksSync(): List<ScheduleTask> = dao.getEnabledTasksSync()

    suspend fun getTaskById(id: Long): ScheduleTask? = dao.getTaskById(id)

    suspend fun getEnabledCount(): Int = dao.getEnabledCount()

    suspend fun insert(task: ScheduleTask): Long = dao.insert(task)

    suspend fun update(task: ScheduleTask) = dao.update(task)

    suspend fun delete(task: ScheduleTask) = dao.delete(task)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun setEnabled(id: Long, isEnabled: Boolean) = dao.setEnabled(id, isEnabled)
}
