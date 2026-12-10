package com.radio.xiaomiapp.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.radio.xiaomiapp.data.entity.RadioStation
import kotlinx.coroutines.flow.Flow

/**
 * 电台 DAO
 * 版本：0.1.0
 */
@Dao
interface RadioStationDao {

    @Query("SELECT * FROM radio_sources ORDER BY isFavorite DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<RadioStation>>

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

    @Query("UPDATE radio_sources SET isFavorite = :favorite, updatedAt = :now WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET connectionStatus = :status, lastCheckedAt = :now WHERE id = :id")
    suspend fun setConnectionStatus(id: Long, status: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE radio_sources SET lastPlayedAt = :now, playCount = playCount + 1 WHERE id = :id")
    suspend fun markPlayed(id: Long, now: Long = System.currentTimeMillis())

    @Query(
        "UPDATE radio_sources SET name = :name, iconUrl = :icon, country = :country, language = :language, " +
            "category = :genre, tags = :tags, streamFormat = :format, website = :website, updatedAt = :now " +
            "WHERE streamUrl = :url"
    )
    suspend fun updateMetadataByUrl(
        url: String,
        name: String,
        icon: String?,
        country: String?,
        language: String?,
        genre: String?,
        tags: String?,
        format: String?,
        website: String?,
        now: Long
    )

    @Query(
        "DELETE FROM radio_sources WHERE id IN (" +
            "SELECT id FROM radio_sources WHERE isFavorite = 0 " +
            "ORDER BY COALESCE(lastPlayedAt, 0) ASC, id ASC LIMIT :limit)"
    )
    suspend fun deleteOldestUnfavorited(limit: Int)

    @Query("DELETE FROM radio_sources WHERE id = :id")
    suspend fun deleteById(id: Long)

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
