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
 * 定时任务 DAO。
 */
@Dao
interface ScheduleTaskDao {

    @Query("SELECT * FROM schedule_tasks ORDER BY isEnabled DESC, startTime ASC")
    fun getAllTasks(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScheduleTask?

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1 ORDER BY startTime ASC")
    fun getEnabledTasks(): Flow<List<ScheduleTask>>

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1 ORDER BY startTime ASC")
    suspend fun getEnabledTasksSync(): List<ScheduleTask>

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

    @Query("SELECT COUNT(*) FROM schedule_tasks WHERE isEnabled = 1")
    suspend fun enabledCount(): Int
}
