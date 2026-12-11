package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.TagNormalizer
import com.radio.xiaomiapp.data.dao.RadioStationDao
import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.sources.StationDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * 电台仓库
 * 0.2.0：整表读取改为分页，避免 CursorWindow 溢出；不再自动生成含废话的电台介绍。
 * 版本：0.2.0
 */
class RadioStationRepository(
    private val dao: RadioStationDao,
    private val scheduleDao: ScheduleTaskDao? = null
) {

    companion object {
        private const val MAX_STATIONS = 5000

        /** 单页 300 行：即使每行标签较长，也远低于 CursorWindow 2MB 上限 */
        private const val PAGE_SIZE = 300

        /** 无意义的占位台名：在没有任何元数据时清理 */
        private val JUNK_NAMES = setOf(
            "online radio", "unspecified name", "default stream", "instreamer",
            "my station name", "radiocaster stream", "stream", "a1radio",
            "unknown", "radio", "live", "test", "my radio"
        )

        private val NAME_NOISE = Regex("[\\s\\u3000()（）\\[\\]【】《》<>·\\-—_,，.。!！?？:：;；'\"“”‘’/\\\\|]+")
    }

    data class ImportResult(val fetched: Int, val inserted: Int, val skipped: Int)

    fun observeAll(): Flow<List<RadioStation>> = dao.observeCount()
        .map { loadAllPaged() }
        .flowOn(Dispatchers.IO)
    fun observeCountries(): Flow<List<String>> = dao.observeCountries()
    fun observeLanguages(): Flow<List<String>> = dao.observeLanguages()
    fun observeGenres(): Flow<List<String>> = dao.observeGenres()
    fun observeProviders(): Flow<List<String>> = dao.observeProviders()

    suspend fun getById(id: Long): RadioStation? = dao.getById(id)
    suspend fun getAll(): List<RadioStation> = loadAllPaged()
    suspend fun findByUrl(url: String): RadioStation? = dao.getByUrl(url)
    suspend fun count(): Int = dao.count()

    /** 分页读取整表，规避单次 CursorWindow 容量上限 */
    private suspend fun loadAllPaged(): List<RadioStation> {
        val result = ArrayList<RadioStation>()
        var offset = 0
        while (true) {
            val page = dao.loadPage(PAGE_SIZE, offset)
            if (page.isEmpty()) break
            result += page
            if (page.size < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        return result
    }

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
        val existingByUrl = runCatching { loadAllPaged().associateBy { it.streamUrl } }
            .getOrElse { emptyMap() }

        val inserts = ArrayList<RadioStation>(unique.size)
        val updates = ArrayList<RadioStation>()

        unique.forEach { draft ->
            val entity = RadioStation(
                name = draft.name.trim().take(120),
                streamUrl = draft.streamUrl.trim(),
                description = draft.description?.trim()?.ifBlank { null },
                website = draft.website,
                programUrl = draft.website,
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
            // 不再按标签拼接通用介绍：没有真实背景信息时保持为空
            val old = existingByUrl[entity.streamUrl]
            if (old == null) {
                inserts += entity
            } else {
                // 已存在：更新元数据，保留收藏/播放次数/最近播放/连接状态
                updates += old.copy(
                    name = entity.name,
                    description = entity.description ?: old.description,
                    website = entity.website ?: old.website,
                    programUrl = entity.programUrl ?: old.programUrl,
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

    /**
     * 导入内置种子电台：按流地址合并，保留用户收藏/播放记录。
     * 返回新增条数。介绍与节目单地址缺失时由种子补齐。
     */
    suspend fun importSeed(seed: List<RadioStation>): Int {
        if (seed.isEmpty()) return 0
        val existing = runCatching { loadAllPaged().associateBy { it.streamUrl } }
            .getOrElse { emptyMap() }
        val inserts = ArrayList<RadioStation>(seed.size)
        val updates = ArrayList<RadioStation>()
        seed.forEach { item ->
            val old = existing[item.streamUrl]
            if (old == null) {
                inserts += item.copy(source = RadioStation.SOURCE_BUILTIN)
            } else {
                val description = old.description?.takeIf { it.isNotBlank() } ?: item.description
                val programUrl = old.programUrl?.takeIf { it.isNotBlank() } ?: item.programUrl
                val website = old.website?.takeIf { it.isNotBlank() } ?: item.website
                if (description != old.description || programUrl != old.programUrl || website != old.website) {
                    updates += old.copy(
                        description = description,
                        programUrl = programUrl,
                        website = website
                    )
                }
            }
        }
        val inserted = runCatching { dao.upsertAll(inserts, updates) }.getOrElse {
            AppLog.e("StationRepository", "内置电台导入失败", it)
            0
        }
        runCatching {
            val count = dao.count()
            if (count > MAX_STATIONS) dao.deleteOldestUnfavorited(count - MAX_STATIONS)
        }
        AppLog.i("StationRepository", "内置电台导入：新增 $inserted，补全 ${updates.size}")
        return inserted
    }

    /**
     * 一次性整理：删除无元数据的占位台、合并同名同国家的重复台。
     * 删除前把定时任务重定向到保留行，避免定时失效。
     * @return Pair(删除重复数, 删除占位台数)
     */
    suspend fun maintainLibrary(): Pair<Int, Int> {
        val all = runCatching { loadAllPaged() }.getOrElse { return 0 to 0 }
        if (all.isEmpty()) return 0 to 0
        val referenced = runCatching { scheduleDao?.referencedSourceIds().orEmpty().toSet() }
            .getOrDefault(emptySet())

        val junk = all.filter { station ->
            nameKey(station.name) in JUNK_NAMES &&
                station.country.isNullOrBlank() &&
                station.language.isNullOrBlank() &&
                station.category.isNullOrBlank()
        }.filter { it.id !in referenced }
        val junkIds = junk.map { it.id }.toSet()

        val groups = all.asSequence()
            .filter { it.id !in junkIds }
            .groupBy { nameKey(it.name) to it.country.orEmpty().lowercase() }
        val removeIds = ArrayList<Long>()
        groups.values.forEach { group ->
            if (group.size <= 1) return@forEach
            val keep = group.maxByOrNull { score(it) } ?: return@forEach
            val from = group.filter { it.id != keep.id }
            scheduleDao?.let { taskDao ->
                runCatching { taskDao.reassignSource(from.map { it.id }, keep.id) }
            }
            removeIds += from.map { it.id }
        }
        runCatching { if (junk.isNotEmpty()) dao.deleteByIds(junk.map { it.id }) }
        runCatching {
            removeIds.chunked(400).forEach { chunk -> dao.deleteByIds(chunk) }
        }
        AppLog.i("StationRepository", "电台整理完成：删除重复 ${removeIds.size}，占位台 ${junk.size}")
        return removeIds.size to junk.size
    }

    private fun nameKey(name: String): String =
        name.lowercase().replace(NAME_NOISE, "")

    private fun score(station: RadioStation): Int =
        (if (station.source == RadioStation.SOURCE_MANUAL) 100 else 0) +
            (if (station.isFavorite) 8 else 0) +
            (if (station.lastPlayedAt != null) 4 else 0) +
            (if (!station.description.isNullOrBlank()) 4 else 0) +
            (if (!station.website.isNullOrBlank()) 2 else 0) +
            (if (station.bitrate > 0) 1 else 0) +
            station.playCount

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

    /** 清除历史版本自动生成的介绍，返回清理条数 */
    suspend fun clearGeneratedDescriptions(): Int =
        runCatching { dao.clearGeneratedDescriptions() }
            .onFailure { AppLog.e("StationRepository", "清理自动生成介绍失败", it) }
            .getOrDefault(0)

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
