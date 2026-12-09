package com.radio.xiaomiapp.data.repository

import com.radio.xiaomiapp.data.dao.RadioSourceDao
import com.radio.xiaomiapp.data.entity.RadioSource
import kotlinx.coroutines.flow.Flow

/**
 * 电台源 Repository —— 薄封装。
 * 在线抓取逻辑在 [com.radio.xiaomiapp.network.RadioSourceFetcher]。
 */
class RadioSourceRepository(private val dao: RadioSourceDao) {

    fun getAllSources(): Flow<List<RadioSource>> = dao.getAllSources()
    suspend fun getAllSourcesSync(): List<RadioSource> = dao.getAllSourcesSync()
    fun getFavoriteSources(): Flow<List<RadioSource>> = dao.getFavoriteSources()
    fun getAllCategories(): Flow<List<String>> = dao.getAllCategories()
    fun getSourcesByCategory(category: String): Flow<List<RadioSource>> = dao.getSourcesByCategory(category)
    fun search(keyword: String): Flow<List<RadioSource>> = dao.searchSources(keyword)

    suspend fun getById(id: Long): RadioSource? = dao.getById(id)
    suspend fun getByUrl(url: String): RadioSource? = dao.getByStreamUrl(url)
    suspend fun count(): Int = dao.count()

    suspend fun upsert(source: RadioSource): Long = dao.insert(source)

    suspend fun upsertAll(sources: List<RadioSource>) = dao.insertAll(sources)

    suspend fun update(source: RadioSource) = dao.update(source)

    suspend fun delete(source: RadioSource) = dao.delete(source)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun toggleFavorite(id: Long) {
        dao.getById(id)?.let { src ->
            dao.updateFavorite(id, !src.isFavorite)
        }
    }

    suspend fun updateConnectionStatus(id: Long, status: String) {
        dao.updateConnectionStatus(id, status, System.currentTimeMillis())
    }

    suspend fun markLastPlayed(id: Long) = dao.updateLastPlayed(id)
}
