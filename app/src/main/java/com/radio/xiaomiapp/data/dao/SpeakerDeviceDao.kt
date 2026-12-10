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
 * 音箱设备 DAO
 * 版本：0.1.2
 */
@Dao
interface SpeakerDeviceDao {

    @Query("SELECT * FROM speaker_devices ORDER BY isDefault DESC, name ASC")
    fun observeAll(): Flow<List<SpeakerDevice>>

    @Query("SELECT COUNT(*) FROM speaker_devices")
    suspend fun count(): Int

    @Query("SELECT * FROM speaker_devices WHERE isDefault = 1 LIMIT 1")
    fun observeDefault(): Flow<SpeakerDevice?>

    @Query("SELECT * FROM speaker_devices WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultSync(): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE id = :id")
    suspend fun getById(id: Long): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE ipAddress = :ip LIMIT 1")
    suspend fun getByIp(ip: String): SpeakerDevice?

    @Query("SELECT * FROM speaker_devices WHERE udn = :udn LIMIT 1")
    suspend fun getByUdn(udn: String): SpeakerDevice?

    @Insert(onConflict = OnConflictStrategy.ABORT)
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

    @Query("UPDATE speaker_devices SET isOnline = :online, lastConnectedAt = :now WHERE id = :id")
    suspend fun setOnline(id: Long, online: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE speaker_devices SET lastSeenAt = :now, isOnline = 1 WHERE ipAddress = :ip")
    suspend fun touchByIp(ip: String, now: Long = System.currentTimeMillis())
}
