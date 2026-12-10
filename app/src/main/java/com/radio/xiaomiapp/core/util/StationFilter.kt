package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation

/**
 * 电台筛选引擎与动态分面统计（纯函数，便于单元测试）
 * 0.1.3：标签归一化、单遍统计、令牌缓存，避免 4481 条数据在主线程重复拆分。
 * 版本：0.1.3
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

    /** 分面 + 每个维度“全部”的计数（忽略自身筛选） */
    data class Stats(val facets: Facets, val allCounts: Map<Dimension, Int>)

    data class Tokens(val languages: List<String>, val genres: List<String>)

    private val DIMENSIONS = Dimension.values().asList()

    private data class CacheEntry(val key: String, val tokens: Tokens)

    private const val CACHE_MAX = 8000
    private val tokenCache = object : LinkedHashMap<Long, CacheEntry>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CacheEntry>?): Boolean =
            size > CACHE_MAX
    }

    /** 拆分多语言/多标签 */
    fun splitTokens(raw: String?): List<String> = TagNormalizer.splitTokens(raw)

    fun languageTokens(station: RadioStation): List<String> = tokensOf(station).languages

    fun genreTokens(station: RadioStation): List<String> = tokensOf(station).genres

    /** 结果缓存：同一电台的语言/风格只归一化一次 */
    @Synchronized
    fun tokensOf(station: RadioStation): Tokens {
        val key = "${station.language}|${station.category}|${station.tags}"
        tokenCache[station.id]?.let { if (it.key == key) return it.tokens }
        val tokens = Tokens(
            languages = TagNormalizer.languageTokens(station.language),
            genres = TagNormalizer.genreTokens(station.category, station.tags)
        )
        tokenCache[station.id] = CacheEntry(key, tokens)
        return tokens
    }

    internal data class CompiledFilter(
        val country: String?,
        val language: String?,
        val genre: String?,
        val status: String?,
        val provider: String?,
        val favoritesOnly: Boolean,
        val query: String
    )

    internal fun compile(filter: StationFilter): CompiledFilter = CompiledFilter(
        country = TagNormalizer.country(filter.country),
        language = TagNormalizer.canonicalLanguageValue(filter.language),
        genre = TagNormalizer.canonicalGenreValue(filter.genre),
        status = filter.status,
        provider = filter.provider,
        favoritesOnly = filter.favoritesOnly,
        query = filter.query.trim()
    )

    fun matches(
        station: RadioStation,
        filter: StationFilter,
        ignore: Dimension? = null
    ): Boolean = matches(station, compile(filter), ignore, tokensOf(station))

    /** 单次匹配；compiled 与 tokens 由上层复用，避免重复分配 */
    internal fun matches(
        station: RadioStation,
        compiled: CompiledFilter,
        ignore: Dimension?,
        tokens: Tokens
    ): Boolean {
        if (ignore != Dimension.COUNTRY && compiled.country != null) {
            val value = TagNormalizer.country(station.country)
            if (!value.equals(compiled.country, ignoreCase = true)) return false
        }
        if (ignore != Dimension.LANGUAGE && compiled.language != null) {
            if (tokens.languages.none { it.equals(compiled.language, ignoreCase = true) }) return false
        }
        if (ignore != Dimension.GENRE && compiled.genre != null) {
            if (tokens.genres.none { it.equals(compiled.genre, ignoreCase = true) }) return false
        }
        if (ignore != Dimension.STATUS && compiled.status != null) {
            if (station.connectionStatus != compiled.status) return false
        }
        if (ignore != Dimension.PROVIDER && compiled.provider != null) {
            if (!station.source.equals(compiled.provider, ignoreCase = true)) return false
        }
        if (compiled.favoritesOnly && !station.isFavorite) return false
        if (compiled.query.isNotEmpty()) {
            val hit = listOfNotNull(
                station.name,
                station.category,
                station.country,
                station.language,
                station.tags,
                station.description,
                // 归一化后的展示词也参与搜索：如“中文”“新闻”
                TagNormalizer.country(station.country),
                tokens.languages.joinToString(" ") { DisplayLabels.language(it) },
                tokens.genres.joinToString(" ") { DisplayLabels.genre(it) }
            ).any { it.contains(compiled.query, ignoreCase = true) }
            if (!hit) return false
        }
        return true
    }

    /** 某一维度下、满足其它所有筛选条件的数量 */
    fun countMatching(
        stations: List<RadioStation>,
        filter: StationFilter,
        ignore: Dimension
    ): Int {
        val compiled = compile(filter)
        return stations.count { matches(it, compiled, ignore, tokensOf(it)) }
    }

    fun build(stations: List<RadioStation>, filter: StationFilter): Facets =
        buildStats(stations, filter).facets

    /**
     * 单遍统计：每台电台只归一化一次语言/风格，同时得到五个维度的选项和“全部”计数。
     */
    fun buildStats(stations: List<RadioStation>, filter: StationFilter): Stats {
        val compiled = compile(filter)
        val counts = DIMENSIONS.associateWith { LinkedHashMap<String, Int>() }
        val totals = DIMENSIONS.associateWith { 0 }.toMutableMap()

        stations.forEach { station ->
            val tokens = tokensOf(station)
            DIMENSIONS.forEach { dimension ->
                if (!matches(station, compiled, dimension, tokens)) return@forEach
                totals[dimension] = (totals[dimension] ?: 0) + 1
                valuesOf(station, dimension, tokens).forEach { value ->
                    val map = counts.getValue(dimension)
                    map[value] = (map[value] ?: 0) + 1
                }
            }
        }

        // 已选值即使为 0 也保留（置于末尾），其余 0 值由 UI 隐藏
        DIMENSIONS.forEach { dimension ->
            val selected = filterValue(filter, dimension) ?: return@forEach
            val canonical = when (dimension) {
                Dimension.COUNTRY -> TagNormalizer.country(selected)
                Dimension.LANGUAGE -> TagNormalizer.canonicalLanguageValue(selected)
                Dimension.GENRE -> TagNormalizer.canonicalGenreValue(selected)
                else -> selected
            } ?: return@forEach
            val map = counts.getValue(dimension)
            if (map.keys.none { it.equals(canonical, ignoreCase = true) }) map[canonical] = 0
        }

        fun options(dimension: Dimension): List<Option> = counts.getValue(dimension).entries
            .map { Option(it.key, it.value) }
            .sortedWith(compareByDescending<Option> { it.count }.thenBy { it.value.lowercase() })

        return Stats(
            facets = Facets(
                countries = options(Dimension.COUNTRY),
                languages = options(Dimension.LANGUAGE),
                genres = options(Dimension.GENRE),
                statuses = options(Dimension.STATUS),
                providers = options(Dimension.PROVIDER)
            ),
            allCounts = totals
        )
    }

    private fun valuesOf(station: RadioStation, dimension: Dimension, tokens: Tokens): List<String> =
        when (dimension) {
            Dimension.COUNTRY -> listOfNotNull(TagNormalizer.country(station.country))
            Dimension.LANGUAGE -> tokens.languages
            Dimension.GENRE -> tokens.genres
            Dimension.STATUS -> listOf(station.connectionStatus)
            Dimension.PROVIDER -> listOf(station.source)
        }.distinctBy { it.lowercase() }

    private fun filterValue(filter: StationFilter, dimension: Dimension): String? = when (dimension) {
        Dimension.COUNTRY -> filter.country
        Dimension.LANGUAGE -> filter.language
        Dimension.GENRE -> filter.genre
        Dimension.STATUS -> filter.status
        Dimension.PROVIDER -> filter.provider
    }
}

object StationFilterEngine {

    data class Computation(
        val filtered: List<RadioStation>,
        val stats: StationFacets.Stats
    )

    fun apply(stations: List<RadioStation>, filter: StationFilter): List<RadioStation> {
        val compiled = StationFacets.compile(filter)
        return stations.asSequence()
            .filter { StationFacets.matches(it, compiled, null, StationFacets.tokensOf(it)) }
            .sortedWith(
                compareByDescending<RadioStation> { it.isFavorite }
                    .thenByDescending { it.lastPlayedAt ?: 0L }
                    .thenBy { it.name.lowercase() }
            )
            .toList()
    }

    /** 一次计算列表与分面，供 ViewModel 在后台线程调用 */
    fun compute(stations: List<RadioStation>, filter: StationFilter): Computation {
        val filtered = apply(stations, filter)
        val stats = StationFacets.buildStats(stations, filter)
        return Computation(filtered, stats)
    }
}
