package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.entity.ScheduleTask
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务仓库
 * 版本：0.1.0
 */
class ScheduleRepository(private val dao: ScheduleTaskDao) {

    fun observeAll(): Flow<List<ScheduleTask>> = dao.observeAll()
    fun observeEnabled(): Flow<List<ScheduleTask>> = dao.observeEnabled()

    suspend fun getById(id: Long): ScheduleTask? = dao.getById(id)
    suspend fun getEnabled(): List<ScheduleTask> = dao.getEnabledSync()
    suspend fun getBySource(sourceId: Long): List<ScheduleTask> = dao.getBySource(sourceId)

    suspend fun insert(task: ScheduleTask): Long = dao.insert(task)
    suspend fun update(task: ScheduleTask) = dao.update(task.copy(updatedAt = System.currentTimeMillis()))
    suspend fun delete(task: ScheduleTask) = dao.deleteById(task.id)
    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)
    suspend fun setLastResult(id: Long, result: String) = dao.setLastResult(id, result)
}
