package com.radio.xiaomiapp.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.radio.xiaomiapp.data.entity.ScheduleTask
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务 DAO
 * 版本：0.1.5
 */
@Dao
interface ScheduleTaskDao {

    @Query("SELECT * FROM schedule_tasks ORDER BY startTime ASC, id ASC")
    fun observeAll(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE id = :id")
    suspend fun getById(id: Long): ScheduleTask?

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1")
    fun observeEnabled(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1")
    suspend fun getEnabledSync(): List<ScheduleTask>

    @Query("SELECT * FROM schedule_tasks WHERE sourceId = :sourceId")
    suspend fun getBySource(sourceId: Long): List<ScheduleTask>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: ScheduleTask): Long

    @Update
    suspend fun update(task: ScheduleTask)

    @Delete
    suspend fun delete(task: ScheduleTask)

    @Query("DELETE FROM schedule_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE schedule_tasks SET isEnabled = :enabled, updatedAt = :now WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE schedule_tasks SET lastResult = :result, lastRunAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun setLastResult(id: Long, result: String, now: Long = System.currentTimeMillis())

    /** 清理重复电台时，把定时任务重定向到保留行 */
    @Query("UPDATE schedule_tasks SET sourceId = :toId, updatedAt = :now WHERE sourceId IN (:fromIds)")
    suspend fun reassignSource(fromIds: List<Long>, toId: Long, now: Long = System.currentTimeMillis())

    @Query("SELECT DISTINCT sourceId FROM schedule_tasks")
    suspend fun referencedSourceIds(): List<Long>
}
