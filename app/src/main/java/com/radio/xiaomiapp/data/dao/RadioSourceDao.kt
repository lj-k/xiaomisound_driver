package com.radio.xiaomiapp.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.flow.Flow

/**
 * 电台源 DAO —— 所有操作均为单线程安全的 Room 操作。
 */
@Dao
interface RadioSourceDao {

    @Query("SELECT * FROM radio_sources ORDER BY isFavorite DESC, name ASC")
    fun getAllSources(): Flow<List<RadioSource>>

    @Query("SELECT * FROM radio_sources ORDER BY isFavorite DESC, name ASC")
    suspend fun getAllSourcesSync(): List<RadioSource>

    @Query("SELECT * FROM radio_sources WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RadioSource?

    @Query("SELECT * FROM radio_sources WHERE streamUrl = :url LIMIT 1")
    suspend fun getByStreamUrl(url: String): RadioSource?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: RadioSource): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(sources: List<RadioSource>)

    @Update
    suspend fun update(source: RadioSource)

    @Delete
    suspend fun delete(source: RadioSource)

    @Query("DELETE FROM radio_sources WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE radio_sources SET connectionStatus = :status, lastCheckedAt = :at WHERE id = :id")
    suspend fun updateConnectionStatus(id: Long, status: String, at: Long)

    @Query("UPDATE radio_sources SET isFavorite = :favorite, updatedAt = :now WHERE id = :id")
    suspend fun updateFavorite(id: Long, favorite: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET lastPlayedAt = :at WHERE id = :id")
    suspend fun updateLastPlayed(id: Long, at: Long = System.currentTimeMillis())

    @Query("SELECT * FROM radio_sources WHERE name LIKE '%' || :keyword || '%' " +
            "OR description LIKE '%' || :keyword || '%' " +
            "OR category LIKE '%' || :keyword || '%' " +
            "ORDER BY name ASC")
    fun searchSources(keyword: String): Flow<List<RadioSource>>

    @Query("SELECT DISTINCT category FROM radio_sources WHERE category IS NOT NULL AND category != '' ORDER BY category ASC")
    fun getAllCategories(): Flow<List<String>>

    @Query("SELECT * FROM radio_sources WHERE connectionStatus = :status ORDER BY name ASC")
    fun getSourcesByStatus(status: String): Flow<List<RadioSource>>

    @Query("SELECT * FROM radio_sources WHERE category = :category ORDER BY name ASC")
    fun getSourcesByCategory(category: String): Flow<List<RadioSource>>

    @Query("SELECT * FROM radio_sources WHERE isFavorite = 1 ORDER BY name ASC")
    fun getFavoriteSources(): Flow<List<RadioSource>>

    @Query("SELECT COUNT(*) FROM radio_sources")
    suspend fun count(): Int
}
