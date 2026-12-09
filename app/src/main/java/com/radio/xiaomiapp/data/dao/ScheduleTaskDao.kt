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
 * ScheduleTask DAO
 * version: 0.0.1
 */
@Dao
interface ScheduleTaskDao {

    @Query("SELECT * FROM schedule_tasks ORDER BY startTime ASC")
    fun getAllTasks(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE id = :id")
    suspend fun getTaskById(id: Long): ScheduleTask?

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1")
    fun getEnabledTasks(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1")
    suspend fun getEnabledTasksSync(): List<ScheduleTask>

    @Query("SELECT COUNT(*) FROM schedule_tasks WHERE isEnabled = 1")
    suspend fun getEnabledCount(): Int

    @Query("UPDATE schedule_tasks SET isEnabled = :isEnabled, updatedAt = :timestamp WHERE id = :id")
    suspend fun setEnabled(id: Long, isEnabled: Boolean, timestamp: Long = System.currentTimeMillis())

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: ScheduleTask): Long

    @Update
    suspend fun update(task: ScheduleTask)

    @Delete
    suspend fun delete(task: ScheduleTask)

    @Query("DELETE FROM schedule_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
