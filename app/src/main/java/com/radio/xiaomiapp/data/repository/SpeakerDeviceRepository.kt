package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.flow.Flow

/**
 * SpeakerDevice Repository
 * version: 0.0.1
 */
class SpeakerDeviceRepository(private val dao: SpeakerDeviceDao) {

    fun getAllDevices(): Flow<List<SpeakerDevice>> = dao.getAllDevices()

    fun getDefaultDevice(): Flow<SpeakerDevice?> = dao.getDefaultDevice()

    fun getOnlineDevices(): Flow<List<SpeakerDevice>> = dao.getOnlineDevices()

    suspend fun getDeviceById(id: Long): SpeakerDevice? = dao.getDeviceById(id)

    suspend fun getDeviceByIp(ipAddress: String): SpeakerDevice? = dao.getDeviceByIp(ipAddress)

    suspend fun getOnlineCount(): Int = dao.getOnlineCount()

    suspend fun insert(device: SpeakerDevice): Long = dao.insert(device)

    suspend fun insertAll(devices: List<SpeakerDevice>) = dao.insertAll(devices)

    suspend fun update(device: SpeakerDevice) = dao.update(device)

    suspend fun delete(device: SpeakerDevice) = dao.delete(device)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun setDefault(id: Long) {
        dao.clearDefault()
        dao.setDefault(id)
    }

    suspend fun updateOnlineStatus(id: Long, isOnline: Boolean) =
        dao.updateOnlineStatus(id, isOnline)
}
