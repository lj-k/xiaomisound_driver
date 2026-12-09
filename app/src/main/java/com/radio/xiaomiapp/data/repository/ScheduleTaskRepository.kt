package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.entity.ScheduleTask
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务 Repository。
 */
class ScheduleTaskRepository(private val dao: ScheduleTaskDao) {

    fun getAllTasks(): Flow<List<ScheduleTask>> = dao.getAllTasks()
    fun getEnabledTasks(): Flow<List<ScheduleTask>> = dao.getEnabledTasks()

    suspend fun getById(id: Long): ScheduleTask? = dao.getById(id)
    suspend fun getEnabledTasksSync(): List<ScheduleTask> = dao.getEnabledTasksSync()

    suspend fun upsert(task: ScheduleTask): Long = dao.insert(task)
    suspend fun update(task: ScheduleTask) = dao.update(task)
    suspend fun delete(task: ScheduleTask) = dao.delete(task)
    suspend fun deleteById(id: Long) = dao.deleteById(id)
    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)
    suspend fun enabledCount(): Int = dao.enabledCount()
}
