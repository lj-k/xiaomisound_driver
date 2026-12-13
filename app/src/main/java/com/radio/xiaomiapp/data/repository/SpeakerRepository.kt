package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.discovery.SpeakerDiscovery
import kotlinx.coroutines.flow.Flow

/**
 * 音箱仓库
 * 版本：0.3.1
 */
class SpeakerRepository(private val dao: SpeakerDeviceDao) {

    fun observeAll(): Flow<List<SpeakerDevice>> = dao.observeAll()
    fun observeDefault(): Flow<SpeakerDevice?> = dao.observeDefault()
    suspend fun count(): Int = dao.count()
    suspend fun getDefault(): SpeakerDevice? = dao.getDefaultSync()
    suspend fun getById(id: Long): SpeakerDevice? = dao.getById(id)

    suspend fun saveDiscovered(discovered: SpeakerDiscovery.DiscoveredSpeaker): SpeakerDevice {
        val existing = (discovered.udn?.let { dao.getByUdn(it) }) ?: dao.getByIp(discovered.ip)
        val now = System.currentTimeMillis()
        if (existing != null) {
            val updated = existing.copy(
                name = discovered.name.ifBlank { existing.name },
                model = discovered.model ?: existing.model,
                ipAddress = discovered.ip,
                dlnaControlUrl = discovered.avTransportUrl ?: existing.dlnaControlUrl,
                dlnaRenderingControlUrl = discovered.renderingControlUrl ?: existing.dlnaRenderingControlUrl,
                location = discovered.location ?: existing.location,
                udn = discovered.udn ?: existing.udn,
                capabilities = discovered.channels.joinToString(",") { it.name.lowercase() },
                isOnline = true,
                lastSeenAt = now,
                lastConnectedAt = now
            )
            dao.update(updated)
            return updated
        }
        val entity = SpeakerDevice(
            name = discovered.name.ifBlank { "小爱音箱" },
            model = discovered.model,
            ipAddress = discovered.ip,
            udn = discovered.udn,
            dlnaControlUrl = discovered.avTransportUrl,
            dlnaRenderingControlUrl = discovered.renderingControlUrl,
            location = discovered.location,
            capabilities = discovered.channels.joinToString(",") { it.name.lowercase() },
            isOnline = true,
            discoveredBy = "discovered",
            lastSeenAt = now,
            lastConnectedAt = now
        )
        val id = dao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun addManual(name: String, ip: String, controlUrl: String? = null): SpeakerDevice {
        val now = System.currentTimeMillis()
        dao.getByIp(ip.trim())?.let { existing ->
            val updated = existing.copy(
                name = name.ifBlank { existing.name },
                dlnaControlUrl = controlUrl?.ifBlank { null } ?: existing.dlnaControlUrl,
                isOnline = true,
                lastSeenAt = now
            )
            dao.update(updated)
            return updated
        }
        val entity = SpeakerDevice(
            name = name.ifBlank { ip },
            ipAddress = ip.trim(),
            dlnaControlUrl = controlUrl?.ifBlank { null },
            discoveredBy = "manual",
            isOnline = true,
            lastSeenAt = now
        )
        val id = dao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun setDefault(device: SpeakerDevice) {
        dao.clearDefault()
        dao.setDefault(device.id)
    }

    suspend fun updateNote(device: SpeakerDevice, note: String?) {
        dao.update(device.copy(note = note?.trim()?.ifBlank { null }))
    }

    suspend fun markOnline(device: SpeakerDevice, online: Boolean) {
        dao.setOnline(device.id, online)
    }

    suspend fun delete(device: SpeakerDevice) {
        dao.deleteById(device.id)
    }

    suspend fun touch(ip: String) {
        dao.touchByIp(ip)
    }
}
