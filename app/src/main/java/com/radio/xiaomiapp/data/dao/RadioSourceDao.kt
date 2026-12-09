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
 * RadioSource DAO
 * version: 0.0.1
 */
@Dao
interface RadioSourceDao {

    @Query("SELECT * FROM radio_sources ORDER BY isFavorite DESC, name ASC")
    fun getAllSources(): Flow<List<RadioSource>>

    @Query("SELECT * FROM radio_sources WHERE id = :id")
    suspend fun getSourceById(id: Long): RadioSource?

    @Query("SELECT * FROM radio_sources WHERE category = :category ORDER BY name ASC")
    fun getSourcesByCategory(category: String): Flow<List<RadioSource>>

    @Query("SELECT DISTINCT category FROM radio_sources WHERE category IS NOT NULL AND category != '' ORDER BY category ASC")
    fun getAllCategories(): Flow<List<String>>

    @Query("SELECT * FROM radio_sources WHERE isFavorite = 1 ORDER BY name ASC")
    fun getFavoriteSources(): Flow<List<RadioSource>>

    @Query("SELECT * FROM radio_sources WHERE connectionStatus = :status")
    fun getSourcesByStatus(status: String): Flow<List<RadioSource>>

    @Query("SELECT COUNT(*) FROM radio_sources")
    suspend fun getSourceCount(): Int

    @Query("SELECT * FROM radio_sources WHERE name LIKE '%' || :query || '%' OR streamUrl LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%'")
    fun searchSources(query: String): Flow<List<RadioSource>>

    @Query("UPDATE radio_sources SET connectionStatus = :status, lastCheckedAt = :timestamp WHERE id = :id")
    suspend fun updateConnectionStatus(id: Long, status: String, timestamp: Long)

    @Query("UPDATE radio_sources SET lastPlayedAt = :timestamp WHERE id = :id")
    suspend fun updateLastPlayed(id: Long, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: Long, isFavorite: Boolean)

    @Query("SELECT * FROM radio_sources WHERE connectionStatus = 'UNTESTED' OR lastCheckedAt IS NULL OR lastCheckedAt < :since")
    suspend fun getUncheckedSources(since: Long): List<RadioSource>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: RadioSource): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sources: List<RadioSource>)

    @Update
    suspend fun update(source: RadioSource)

    @Delete
    suspend fun delete(source: RadioSource)

    @Query("DELETE FROM radio_sources WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM radio_sources WHERE source = :source")
    suspend fun deleteBySource(source: String)
}
