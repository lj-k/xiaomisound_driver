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
 * 音箱设备 DAO。
 */
@Dao
interface SpeakerDeviceDao {

    @Query("SELECT * FROM speaker_devices ORDER BY isDefault DESC, name ASC")
    fun getAllDevices(): Flow<List<SpeakerDevice>>

    @Query("SELECT * FROM speaker_devices ORDER BY isDefault DESC, name ASC")
    suspend fun getAllDevicesSync(): List<SpeakerDevice>

    @Query("SELECT * FROM speaker_devices WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE ipAddress = :ip LIMIT 1")
    suspend fun getByIp(ip: String): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE isDefault = 1 LIMIT 1")
    fun getDefaultDevice(): Flow<SpeakerDevice?>

    @Query("SELECT * FROM speaker_devices WHERE isOnline = 1 ORDER BY name ASC")
    fun getOnlineDevices(): Flow<List<SpeakerDevice>>

    @Query("SELECT * FROM speaker_devices WHERE isOnline = 1")
    suspend fun getOnlineDevicesSync(): List<SpeakerDevice>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(device: SpeakerDevice): Long

    @Update
    suspend fun update(device: SpeakerDevice)

    @Delete
    suspend fun delete(device: SpeakerDevice)

    @Query("DELETE FROM speaker_devices WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE speaker_devices SET isDefault = 0")
    suspend fun clearDefault()

    @Query("UPDATE speaker_devices SET isDefault = 1 WHERE id = :id")
    suspend fun setDefault(id: Long)

    @Query("UPDATE speaker_devices SET isOnline = :online, lastConnectedAt = :at WHERE id = :id")
    suspend fun updateOnlineStatus(id: Long, online: Boolean, at: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM speaker_devices")
    suspend fun count(): Int
}
