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
}
