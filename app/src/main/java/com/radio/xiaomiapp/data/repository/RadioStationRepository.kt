package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.dao.RadioStationDao
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.sources.StationDraft
import kotlinx.coroutines.flow.Flow

/**
 * 电台仓库
 * 版本：0.1.0
 */
class RadioStationRepository(private val dao: RadioStationDao) {

    companion object {
        private const val MAX_STATIONS = 5000
    }

    data class ImportResult(val fetched: Int, val inserted: Int, val skipped: Int)

    fun observeAll(): Flow<List<RadioStation>> = dao.observeAll()
    fun observeCountries(): Flow<List<String>> = dao.observeCountries()
    fun observeLanguages(): Flow<List<String>> = dao.observeLanguages()
    fun observeGenres(): Flow<List<String>> = dao.observeGenres()
    fun observeProviders(): Flow<List<String>> = dao.observeProviders()

    suspend fun getById(id: Long): RadioStation? = dao.getById(id)
    suspend fun findByUrl(url: String): RadioStation? = dao.getByUrl(url)
    suspend fun count(): Int = dao.count()

    suspend fun addManual(station: RadioStation): Long {
        val existing = dao.getByUrl(station.streamUrl)
        if (existing != null) return existing.id
        return dao.insertIgnore(station)
    }

    suspend fun importDrafts(drafts: List<StationDraft>): ImportResult {
        val now = System.currentTimeMillis()
        val unique = drafts
            .filter { it.streamUrl.startsWith("http") && it.name.isNotBlank() }
            .distinctBy { it.streamUrl }
        val entities = unique.map { draft ->
            RadioStation(
                name = draft.name.trim().take(120),
                streamUrl = draft.streamUrl.trim(),
                description = draft.description,
                website = draft.website,
                iconUrl = draft.logoUrl,
                category = draft.genre,
                language = draft.language,
                country = draft.country,
                source = draft.provider,
                tags = draft.tags,
                streamFormat = draft.streamFormat,
                bitrate = draft.bitrate,
                codec = draft.codec,
                createdAt = now,
                updatedAt = now
            )
        }
        val ids = runCatching { dao.insertIgnoreAll(entities) }.getOrElse {
            AppLog.e("StationRepository", "批量导入失败", it)
            emptyList()
        }
        val inserted = ids.count { it != -1L }

        // 已存在的同一 streamUrl 只更新元数据，保留收藏/播放次数/最近播放
        unique.forEach { draft ->
            runCatching {
                dao.updateMetadataByUrl(
                    url = draft.streamUrl.trim(),
                    name = draft.name.trim().take(120),
                    icon = draft.logoUrl,
                    country = draft.country,
                    language = draft.language,
                    genre = draft.genre,
                    tags = draft.tags,
                    format = draft.streamFormat,
                    website = draft.website,
                    now = now
                )
            }
        }

        // 库内上限 5000，优先清理未收藏且最久未播放
        runCatching {
            val count = dao.count()
            if (count > MAX_STATIONS) {
                dao.deleteOldestUnfavorited(count - MAX_STATIONS)
            }
        }

        return ImportResult(unique.size, inserted, unique.size - inserted)
    }

    suspend fun toggleFavorite(station: RadioStation) {
        dao.setFavorite(station.id, !station.isFavorite)
    }

    suspend fun setConnectionStatus(id: Long, status: String) {
        dao.setConnectionStatus(id, status)
    }

    suspend fun markPlayed(id: Long) {
        runCatching { dao.markPlayed(id) }
    }

    suspend fun update(station: RadioStation) {
        dao.update(station.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun delete(station: RadioStation) {
        dao.deleteById(station.id)
    }

    suspend fun deleteBySource(source: String) {
        dao.deleteBySource(source)
    }

    suspend fun deleteAll() {
        dao.deleteAll()
    }
}
