package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.flow.Flow

/**
 * 音箱设备 Repository。
 */
class SpeakerDeviceRepository(private val dao: SpeakerDeviceDao) {

    fun getAllDevices(): Flow<List<SpeakerDevice>> = dao.getAllDevices()
    suspend fun getAllDevicesSync(): List<SpeakerDevice> = dao.getAllDevicesSync()
    fun getOnlineDevices(): Flow<List<SpeakerDevice>> = dao.getOnlineDevices()
    fun getDefaultDevice(): Flow<SpeakerDevice?> = dao.getDefaultDevice()

    suspend fun getById(id: Long): SpeakerDevice? = dao.getById(id)
    suspend fun getByIp(ip: String): SpeakerDevice? = dao.getByIp(ip)
    suspend fun getOnlineDevicesSync(): List<SpeakerDevice> = dao.getOnlineDevicesSync()
    suspend fun count(): Int = dao.count()

    /** 自动去重，按 IP 合并发现的设备（更新 token / 名字） */
    suspend fun upsert(device: SpeakerDevice): SpeakerDevice {
        val existing = dao.getByIp(device.ipAddress)
        return if (existing != null) {
            val merged = existing.copy(
                name = device.name.ifBlank { existing.name },
                model = device.model ?: existing.model,
                token = device.token.ifBlank { existing.token },
                isOnline = true,
                lastConnectedAt = System.currentTimeMillis()
            )
            dao.update(merged)
            merged
        } else {
            val id = dao.insert(device)
            device.copy(id = id, isOnline = true)
        }
    }

    suspend fun delete(device: SpeakerDevice) = dao.delete(device)
    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun setDefault(id: Long) {
        dao.clearDefault()
        dao.setDefault(id)
    }

    suspend fun updateOnlineStatus(id: Long, online: Boolean) =
        dao.updateOnlineStatus(id, online)
}
