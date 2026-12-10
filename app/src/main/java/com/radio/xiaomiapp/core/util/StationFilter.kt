package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation

/**
 * 电台筛选引擎与动态分面统计（纯函数，便于单元测试）
 * 版本：0.1.2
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

object StationFacets {

    enum class Dimension { COUNTRY, LANGUAGE, GENRE, STATUS, PROVIDER }

    data class Option(val value: String, val count: Int)

    data class Facets(
        val countries: List<Option>,
        val languages: List<Option>,
        val genres: List<Option>,
        val statuses: List<Option>,
        val providers: List<Option>
    )

    private val SPLITTER = Regex("[,，;；/|、]")

    /** 拆分多语言，例如 "chinese,japanese" → [chinese, japanese] */
    fun splitTokens(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SPLITTER)
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("unknown", true) && !it.equals("未知", true) }
            .distinctBy { it.lowercase() }
    }

    fun languageTokens(station: RadioStation): List<String> = splitTokens(station.language)

    /** 风格标签 = 分类 + 标签串，拆分后去重 */
    fun genreTokens(station: RadioStation): List<String> =
        (splitTokens(station.category) + splitTokens(station.tags))
            .distinctBy { it.lowercase() }
            .take(12)

    fun matches(station: RadioStation, filter: StationFilter, ignore: Dimension? = null): Boolean {
        if (ignore != Dimension.COUNTRY && filter.country != null) {
            if (!station.country.equals(filter.country, ignoreCase = true)) return false
        }
        if (ignore != Dimension.LANGUAGE && filter.language != null) {
            if (languageTokens(station).none { it.equals(filter.language, ignoreCase = true) }) return false
        }
        if (ignore != Dimension.GENRE && filter.genre != null) {
            if (genreTokens(station).none { it.equals(filter.genre, ignoreCase = true) }) return false
        }
        if (ignore != Dimension.STATUS && filter.status != null) {
            if (station.connectionStatus != filter.status) return false
        }
        if (ignore != Dimension.PROVIDER && filter.provider != null) {
            if (!station.source.equals(filter.provider, ignoreCase = true)) return false
        }
        if (filter.favoritesOnly && !station.isFavorite) return false
        val query = filter.query.trim()
        if (query.isNotEmpty()) {
            val hit = listOfNotNull(
                station.name,
                station.category,
                station.country,
                station.language,
                station.tags,
                station.description
            ).any { it.contains(query, ignoreCase = true) }
            if (!hit) return false
        }
        return true
    }

    /** 某一维度下、满足其它所有筛选条件的数量 */
    fun countMatching(
        stations: List<RadioStation>,
        filter: StationFilter,
        ignore: Dimension
    ): Int = stations.count { matches(it, filter, ignore) }

    fun build(stations: List<RadioStation>, filter: StationFilter): Facets {
        return Facets(
            countries = options(stations, filter, Dimension.COUNTRY),
            languages = options(stations, filter, Dimension.LANGUAGE),
            genres = options(stations, filter, Dimension.GENRE),
            statuses = options(stations, filter, Dimension.STATUS),
            providers = options(stations, filter, Dimension.PROVIDER)
        )
    }

    private fun options(
        stations: List<RadioStation>,
        filter: StationFilter,
        dimension: Dimension
    ): List<Option> {
        val counts = LinkedHashMap<String, Int>()
        stations.forEach { station ->
            if (!matches(station, filter, dimension)) return@forEach
            val values: List<String> = when (dimension) {
                Dimension.COUNTRY -> listOfNotNull(station.country?.trim()?.takeIf { it.isNotBlank() })
                Dimension.LANGUAGE -> languageTokens(station)
                Dimension.GENRE -> genreTokens(station)
                Dimension.STATUS -> listOf(station.connectionStatus)
                Dimension.PROVIDER -> listOf(station.source)
            }
            values.distinctBy { it.lowercase() }.forEach { value ->
                counts[value] = (counts[value] ?: 0) + 1
            }
        }
        // 已选值即使为 0 也保留（置于末尾），其余 0 值由 UI 隐藏
        filterValue(filter, dimension)?.let { selected ->
            if (counts.keys.none { it.equals(selected, ignoreCase = true) }) {
                counts[selected] = 0
            }
        }
        return counts.entries
            .map { Option(it.key, it.value) }
            .sortedWith(compareByDescending<Option> { it.count }.thenBy { it.value.lowercase() })
    }

    private fun filterValue(filter: StationFilter, dimension: Dimension): String? = when (dimension) {
        Dimension.COUNTRY -> filter.country
        Dimension.LANGUAGE -> filter.language
        Dimension.GENRE -> filter.genre
        Dimension.STATUS -> filter.status
        Dimension.PROVIDER -> filter.provider
    }
}

object StationFilterEngine {

    fun apply(stations: List<RadioStation>, filter: StationFilter): List<RadioStation> {
        return stations.asSequence()
            .filter { StationFacets.matches(it, filter) }
            .sortedWith(
                compareByDescending<RadioStation> { it.isFavorite }
                    .thenByDescending { it.lastPlayedAt ?: 0L }
                    .thenBy { it.name.lowercase() }
            )
            .toList()
    }
}
