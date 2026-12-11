package com.radio.xiaomiapp.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.radio.xiaomiapp.data.entity.RadioStation
import kotlinx.coroutines.flow.Flow

/**
 * 电台 DAO
 * 0.2.0：整表查询改为分页加载，避免数千条长文本一次性读入触发 CursorWindow 越界崩溃。
 * 版本：0.2.0
 */
@Dao
interface RadioStationDao {

    /** 轻量失效信号：任何写库都会重新发射，不携带大字段 */
    @Query("SELECT COUNT(*) FROM radio_sources")
    fun observeCount(): Flow<Int>

    /** 固定按名称排序，不随收藏/最近播放动态重排 */
    @Query("SELECT * FROM radio_sources ORDER BY name COLLATE NOCASE ASC LIMIT :limit OFFSET :offset")
    suspend fun loadPage(limit: Int, offset: Int): List<RadioStation>

    @Query("SELECT * FROM radio_sources WHERE id = :id")
    suspend fun getById(id: Long): RadioStation?

    @Query("SELECT * FROM radio_sources WHERE streamUrl = :url LIMIT 1")
    suspend fun getByUrl(url: String): RadioStation?

    @Query("SELECT COUNT(*) FROM radio_sources")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(station: RadioStation): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(stations: List<RadioStation>): List<Long>

    @Update
    suspend fun update(station: RadioStation)

    @Update
    suspend fun updateAll(stations: List<RadioStation>)

    /** 导入时一次性插入/更新，避免 4000+ 条逐条写引发大量 Flow 回调 */
    @Transaction
    suspend fun upsertAll(inserts: List<RadioStation>, updates: List<RadioStation>): Int {
        val ids = if (inserts.isNotEmpty()) insertIgnoreAll(inserts) else emptyList()
        if (updates.isNotEmpty()) updateAll(updates)
        return ids.count { it != -1L }
    }

    @Query("UPDATE radio_sources SET isFavorite = :favorite, updatedAt = :now WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET connectionStatus = :status, lastCheckedAt = :now WHERE id = :id")
    suspend fun setConnectionStatus(id: Long, status: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET connectionStatus = :status, lastCheckedAt = :now WHERE id IN (:ids)")
    suspend fun setConnectionStatusBatch(ids: List<Long>, status: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET lastPlayedAt = :now, playCount = playCount + 1 WHERE id = :id")
    suspend fun markPlayed(id: Long, now: Long = System.currentTimeMillis())

    /** 清理旧版本按标签拼接生成的介绍（含固定结尾废话），保留真实介绍 */
    @Query(
        "UPDATE radio_sources SET description = NULL " +
            "WHERE description LIKE '%可在本应用中直接收听；实际节目以电台播出为准。%'"
    )
    suspend fun clearGeneratedDescriptions(): Int

    @Query(
        "DELETE FROM radio_sources WHERE id IN (" +
            "SELECT id FROM radio_sources WHERE isFavorite = 0 " +
            "ORDER BY COALESCE(lastPlayedAt, 0) ASC, id ASC LIMIT :limit)"
    )
    suspend fun deleteOldestUnfavorited(limit: Int)

    @Query("DELETE FROM radio_sources WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM radio_sources WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM radio_sources WHERE source = :source")
    suspend fun deleteBySource(source: String)

    @Query("DELETE FROM radio_sources")
    suspend fun deleteAll()

    @Query("SELECT DISTINCT country FROM radio_sources WHERE country IS NOT NULL AND country != '' ORDER BY country")
    fun observeCountries(): Flow<List<String>>

    @Query("SELECT DISTINCT language FROM radio_sources WHERE language IS NOT NULL AND language != '' ORDER BY language")
    fun observeLanguages(): Flow<List<String>>

    @Query("SELECT DISTINCT category FROM radio_sources WHERE category IS NOT NULL AND category != '' ORDER BY category")
    fun observeGenres(): Flow<List<String>>

    @Query("SELECT DISTINCT source FROM radio_sources ORDER BY source")
    fun observeProviders(): Flow<List<String>>
}
