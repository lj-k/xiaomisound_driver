package com.radio.xiaomiapp.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.flow.Flow

/**
 * SpeakerDevice DAO
 * version: 0.0.1
 */
@Dao
interface SpeakerDeviceDao {

    @Query("SELECT * FROM speaker_devices ORDER BY isDefault DESC, name ASC")
    fun getAllDevices(): Flow<List<SpeakerDevice>>

    @Query("SELECT * FROM speaker_devices WHERE id = :id")
    suspend fun getDeviceById(id: Long): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE ipAddress = :ipAddress")
    suspend fun getDeviceByIp(ipAddress: String): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE isDefault = 1 LIMIT 1")
    fun getDefaultDevice(): Flow<SpeakerDevice?>

    @Query("SELECT * FROM speaker_devices WHERE isOnline = 1")
    fun getOnlineDevices(): Flow<List<SpeakerDevice>>

    @Query("UPDATE speaker_devices SET isDefault = 0")
    suspend fun clearDefault()

    @Query("UPDATE speaker_devices SET isDefault = 1 WHERE id = :id")
    suspend fun setDefault(id: Long)

    @Query("UPDATE speaker_devices SET isOnline = :isOnline, lastConnectedAt = :timestamp WHERE id = :id")
    suspend fun updateOnlineStatus(id: Long, isOnline: Boolean, timestamp: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM speaker_devices WHERE isOnline = 1")
    suspend fun getOnlineCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(device: SpeakerDevice): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(devices: List<SpeakerDevice>)

    @Update
    suspend fun update(device: SpeakerDevice)

    @Delete
    suspend fun delete(device: SpeakerDevice)

    @Query("DELETE FROM speaker_devices WHERE id = :id")
    suspend fun deleteById(id: Long)
}
