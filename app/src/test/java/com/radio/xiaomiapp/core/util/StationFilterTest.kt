package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 组合筛选单元测试
 * 版本：0.1.0
 */
class StationFilterTest {

    private val stations = listOf(
        RadioStation(id = 1, name = "中国之声", streamUrl = "http://a/1.mp3", country = "中国", language = "中文", category = "新闻", source = "radio_browser", isFavorite = true),
        RadioStation(id = 2, name = "音乐广播", streamUrl = "http://a/2.mp3", country = "中国", language = "中文", category = "音乐", source = "fm365"),
        RadioStation(id = 3, name = "BBC Radio", streamUrl = "http://a/3.mp3", country = "英国", language = "英语", category = "新闻", source = "radio_browser"),
        RadioStation(id = 4, name = "Jazz FM", streamUrl = "http://a/4.mp3", country = "美国", language = "英语", category = "爵士", source = "radiobunny", connectionStatus = RadioStation.STATUS_CONNECTABLE)
    )

    @Test
    fun emptyFilter_returnsAllSortedByFavorite() {
        val result = StationFilterEngine.apply(stations, StationFilter())
        assertEquals(4, result.size)
        assertEquals("中国之声", result.first().name)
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
        val news = facets.genres.first { it.value == "新闻" }
        assertEquals(2, news.count)

        val selectedZero = StationFacets.build(stations, StationFilter(country = "不存在"))
        val option = selectedZero.countries.first { it.value == "不存在" }
        assertEquals(0, option.count)
    }

    @Test
    fun facets_changeWithOtherFilters() {
        // 选中“英国”后，音乐/爵士在当前结果中为 0，应从下拉选项中消失
        val facets = StationFacets.build(stations, StationFilter(country = "英国"))
        assertEquals(null, facets.genres.firstOrNull { it.value == "音乐" })
        assertEquals(null, facets.genres.firstOrNull { it.value == "爵士" })
        val news = facets.genres.first { it.value == "新闻" }
        assertEquals(1, news.count)
        // 地区维度忽略自身筛选，仍展示其它可选地区及计数
        val china = facets.countries.first { it.value == "中国" }
        assertEquals(2, china.count)
    }
}
