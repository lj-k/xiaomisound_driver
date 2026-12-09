package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.RadioSourceDao
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.flow.Flow

/**
 * RadioSource Repository
 * version: 0.0.1
 */
class RadioSourceRepository(private val dao: RadioSourceDao) {

    fun getAllSources(): Flow<List<RadioSource>> = dao.getAllSources()

    fun getSourcesByCategory(category: String): Flow<List<RadioSource>> =
        dao.getSourcesByCategory(category)

    fun getAllCategories(): Flow<List<String>> = dao.getAllCategories()

    fun getFavoriteSources(): Flow<List<RadioSource>> = dao.getFavoriteSources()

    fun getSourcesByStatus(status: String): Flow<List<RadioSource>> =
        dao.getSourcesByStatus(status)

    fun searchSources(query: String): Flow<List<RadioSource>> = dao.searchSources(query)

    suspend fun getSourceById(id: Long): RadioSource? = dao.getSourceById(id)

    suspend fun getSourceCount(): Int = dao.getSourceCount()

    suspend fun getUncheckedSources(since: Long): List<RadioSource> =
        dao.getUncheckedSources(since)

    suspend fun insert(source: RadioSource): Long = dao.insert(source)

    suspend fun insertAll(sources: List<RadioSource>) = dao.insertAll(sources)

    suspend fun update(source: RadioSource) = dao.update(source)

    suspend fun delete(source: RadioSource) = dao.delete(source)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun updateConnectionStatus(id: Long, status: String, timestamp: Long = System.currentTimeMillis()) =
        dao.updateConnectionStatus(id, status, timestamp)

    suspend fun updateLastPlayed(id: Long) = dao.updateLastPlayed(id)

    suspend fun updateFavorite(id: Long, isFavorite: Boolean) = dao.updateFavorite(id, isFavorite)

    suspend fun deleteBySource(source: String) = dao.deleteBySource(source)
}
