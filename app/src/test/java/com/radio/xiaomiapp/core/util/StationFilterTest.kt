package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 组合筛选单元测试
 * 版本：0.1.2
 */
class StationFilterTest {

    private val stations = listOf(
        RadioStation(id = 1, name = "中国之声", streamUrl = "http://a/1.mp3", country = "中国", language = "中文", category = "新闻", source = "radio_browser", isFavorite = true),
        RadioStation(id = 2, name = "音乐广播", streamUrl = "http://a/2.mp3", country = "中国", language = "中文", category = "音乐", source = "fm365"),
        RadioStation(id = 3, name = "BBC Radio", streamUrl = "http://a/3.mp3", country = "英国", language = "英语", category = "新闻", source = "radio_browser"),
        RadioStation(id = 4, name = "Jazz FM", streamUrl = "http://a/4.mp3", country = "美国", language = "英语", category = "爵士", source = "radiobunny", connectionStatus = RadioStation.STATUS_CONNECTABLE)
    )

    @Test
    fun emptyFilter_returnsAllSortedByName() {
        val result = StationFilterEngine.apply(stations, StationFilter())
        assertEquals(4, result.size)
        assertEquals("BBC Radio", result.first().name)
        assertEquals(listOf("BBC Radio", "Jazz FM", "中国之声", "音乐广播"), result.map { it.name })
    }

    @Test
    fun andCombination() {
        val filter = StationFilter(country = "中国", genre = "新闻")
        val result = StationFilterEngine.apply(stations, filter)
        assertEquals(1, result.size)
        assertEquals("中国之声", result[0].name)
    }

    @Test
    fun favoritesOnly() {
        val result = StationFilterEngine.apply(stations, StationFilter(favoritesOnly = true))
        assertEquals(1, result.size)
        assertEquals(1L, result[0].id)
    }

    @Test
    fun searchMatchesNameAndTags() {
        val result = StationFilterEngine.apply(stations, StationFilter(query = "jazz"))
        assertEquals(1, result.size)
        assertEquals(4L, result[0].id)
    }

    @Test
    fun statusFilter() {
        val result = StationFilterEngine.apply(
            stations,
            StationFilter(status = RadioStation.STATUS_CONNECTABLE)
        )
        assertEquals(1, result.size)
    }

    @Test
    fun providerFilter() {
        val result = StationFilterEngine.apply(stations, StationFilter(provider = "fm365"))
        assertEquals(1, result.size)
        assertEquals("音乐广播", result[0].name)
    }

    @Test
    fun languageFilter_splitsMultiLanguage() {
        val multi = listOf(
            RadioStation(id = 1, name = "双语台", streamUrl = "http://a/1", language = "chinese, japanese"),
            RadioStation(id = 2, name = "英语台", streamUrl = "http://a/2", language = "english")
        )
        assertEquals(1, StationFilterEngine.apply(multi, StationFilter(language = "japanese")).size)
        assertEquals(1, StationFilterEngine.apply(multi, StationFilter(language = "chinese")).size)
        assertEquals(0, StationFilterEngine.apply(multi, StationFilter(language = "korean")).size)
    }

    @Test
    fun facets_countsAndZeroSelectionKept() {
        val filter = StationFilter()
        val facets = StationFacets.build(stations, filter)
        val china = facets.countries.first { it.value == "中国" }
        assertEquals(2, china.count)
        val news = facets.genres.first { it.value == "news" }
        assertEquals(2, news.count)

        val selectedZero = StationFacets.build(stations, StationFilter(country = "不存在"))
        val option = selectedZero.countries.first { it.value == "不存在" }
        assertEquals(0, option.count)
    }

    @Test
    fun facets_changeWithOtherFilters() {
        // 选中“英国”后，音乐/爵士在当前结果中为 0，应从下拉选项中消失
        val facets = StationFacets.build(stations, StationFilter(country = "英国"))
        assertEquals(null, facets.genres.firstOrNull { it.value == "music" })
        assertEquals(null, facets.genres.firstOrNull { it.value == "jazz" })
        val news = facets.genres.first { it.value == "news" }
        assertEquals(1, news.count)
        // 地区维度忽略自身筛选，仍展示其它可选地区及计数
        val china = facets.countries.first { it.value == "中国" }
        assertEquals(2, china.count)
    }

    // ===== corner case（0.1.2）=====

    @Test
    fun emptyStations_returnsEmptyAndZeroFacetKept() {
        assertEquals(0, StationFilterEngine.apply(emptyList(), StationFilter()).size)
        val facets = StationFacets.build(emptyList(), StationFilter(country = "X"))
        assertEquals(1, facets.countries.size)
        assertEquals(0, facets.countries[0].count)
    }

    @Test
    fun providerFilter_isCaseInsensitive() {
        val result = StationFilterEngine.apply(stations, StationFilter(provider = "FM365"))
        assertEquals(1, result.size)
        assertEquals("音乐广播", result[0].name)
    }

    @Test
    fun splitTokens_multiSeparatorsAndUnknown() {
        val tokens = StationFacets.splitTokens("chinese，japanese; korean/k-pop|cantonese、mandarin")
        assertEquals(listOf("chinese", "japanese", "korean", "k-pop", "cantonese", "mandarin"), tokens)
        assertEquals(listOf("chinese"), StationFacets.splitTokens("unknown,未知,UNKNOWN,chinese"))
    }

    @Test
    fun genreTokens_cappedAt12() {
        val station = RadioStation(
            id = 1,
            name = "多风格",
            streamUrl = "http://a/1",
            category = (1..20).joinToString(",") { "g$it" }
        )
        assertEquals(12, StationFacets.genreTokens(station).size)
    }

    @Test
    fun combinationNoResult_returnsEmpty() {
        assertEquals(
            0,
            StationFilterEngine.apply(stations, StationFilter(country = "美国", genre = "新闻")).size
        )
    }

    @Test
    fun queryMatchesTagsAndDescription() {
        val list = listOf(
            RadioStation(id = 1, name = "A", streamUrl = "http://a/1", tags = "jazz,blues"),
            RadioStation(id = 2, name = "B", streamUrl = "http://a/2", description = "深夜新闻")
        )
        assertEquals(1, StationFilterEngine.apply(list, StationFilter(query = "BLUES")).size)
        assertEquals(1, StationFilterEngine.apply(list, StationFilter(query = "新闻")).size)
        assertEquals(2, StationFilterEngine.apply(list, StationFilter(query = "  ")).size)
    }

    @Test
    fun sorting_isFixedByNameIgnoringPlayHistory() {
        val list = listOf(
            RadioStation(id = 1, name = "B台", streamUrl = "http://a/1", lastPlayedAt = 100L),
            RadioStation(id = 2, name = "A台", streamUrl = "http://a/2", lastPlayedAt = 200L),
            RadioStation(id = 3, name = "C台", streamUrl = "http://a/3")
        )
        val result = StationFilterEngine.apply(list, StationFilter())
        assertEquals(listOf(2L, 1L, 3L), result.map { it.id })
    }
}
