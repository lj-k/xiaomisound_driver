package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation

/**
 * 电台筛选引擎（纯函数，便于单元测试）
 * 版本：0.1.0
 */
data class StationFilter(
    val query: String = "",
    val country: String? = null,
    val language: String? = null,
    val genre: String? = null,
    val status: String? = null,
    val provider: String? = null,
    val favoritesOnly: Boolean = false
) {
    val isActive: Boolean
        get() = query.isNotBlank() || country != null || language != null || genre != null ||
            status != null || provider != null || favoritesOnly
}

object StationFilterEngine {

    fun apply(stations: List<RadioStation>, filter: StationFilter): List<RadioStation> {
        val query = filter.query.trim()
        return stations.asSequence()
            .filter { station ->
                filter.country == null || station.country.equals(filter.country, ignoreCase = true)
            }
            .filter { station ->
                filter.language == null || station.language.equals(filter.language, ignoreCase = true)
            }
            .filter { station ->
                filter.genre == null || station.category.equals(filter.genre, ignoreCase = true)
            }
            .filter { station ->
                filter.status == null || station.connectionStatus == filter.status
            }
            .filter { station ->
                filter.provider == null || station.source == filter.provider
            }
            .filter { station -> !filter.favoritesOnly || station.isFavorite }
            .filter { station ->
                if (query.isBlank()) return@filter true
                listOfNotNull(
                    station.name,
                    station.category,
                    station.country,
                    station.language,
                    station.tags,
                    station.description
                ).any { it.contains(query, ignoreCase = true) }
            }
            .sortedWith(
                compareByDescending<RadioStation> { it.isFavorite }
                    .thenByDescending { it.lastPlayedAt ?: 0L }
                    .thenBy { it.name.lowercase() }
            )
            .toList()
    }
}
