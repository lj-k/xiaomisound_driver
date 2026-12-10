package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.TagNormalizer
import com.radio.xiaomiapp.data.dao.RadioStationDao
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.sources.StationDraft
import kotlinx.coroutines.flow.Flow

/**
 * 电台仓库
 * 版本：0.1.4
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
    suspend fun getAll(): List<RadioStation> = dao.getAll()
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
        val existingByUrl = runCatching { dao.getAll().associateBy { it.streamUrl } }
            .getOrElse { emptyMap() }

        val inserts = ArrayList<RadioStation>(unique.size)
        val updates = ArrayList<RadioStation>()

        unique.forEach { draft ->
            val entity = RadioStation(
                name = draft.name.trim().take(120),
                streamUrl = draft.streamUrl.trim(),
                description = draft.description,
                website = draft.website,
                iconUrl = draft.logoUrl,
                // 入库即归一化，保证不同站点写法的国家/语言/风格一致
                category = TagNormalizer.genreTokens(draft.genre, null)
                    .joinToString(", ").ifBlank { null },
                language = TagNormalizer.languageTokens(draft.language)
                    .joinToString(", ").ifBlank { null },
                country = TagNormalizer.country(draft.country),
                source = draft.provider,
                tags = draft.tags?.trim()?.ifBlank { null },
                streamFormat = draft.streamFormat,
                bitrate = draft.bitrate,
                codec = draft.codec,
                createdAt = now,
                updatedAt = now
            )
            val old = existingByUrl[entity.streamUrl]
            if (old == null) {
                inserts += entity
            } else {
                // 已存在：更新元数据，保留收藏/播放次数/最近播放/连接状态
                updates += old.copy(
                    name = entity.name,
                    description = entity.description ?: old.description,
                    website = entity.website ?: old.website,
                    iconUrl = entity.iconUrl ?: old.iconUrl,
                    category = entity.category ?: old.category,
                    language = entity.language ?: old.language,
                    country = entity.country ?: old.country,
                    tags = entity.tags ?: old.tags,
                    streamFormat = entity.streamFormat ?: old.streamFormat,
                    bitrate = if (entity.bitrate > 0) entity.bitrate else old.bitrate,
                    codec = entity.codec ?: old.codec,
                    updatedAt = now
                )
            }
        }

        // 单事务写入：只触发一次 Room 失效通知，避免 UI 收到数千次增量更新
        val inserted = runCatching { dao.upsertAll(inserts, updates) }.getOrElse {
            AppLog.e("StationRepository", "批量导入失败", it)
            0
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

    suspend fun setConnectionStatusBatch(ids: List<Long>, status: String) {
        if (ids.isEmpty()) return
        dao.setConnectionStatusBatch(ids, status)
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
