package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.ScheduleTask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * 定时时间计算单元测试
 * 版本：0.1.0
 */
class TimeUtilsTest {

    private lateinit var originalZone: TimeZone

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun nextStart_daily_returnsTodayWhenFuture() {
        val from = millis(2026, 12, 10, 7, 0)
        val next = TimeUtils.nextStart("08:00", ScheduleTask.REPEAT_DAILY, 0, from)
        assertNotNull(next)
        assertEquals(millis(2026, 12, 10, 8, 0), next)
    }

    @Test
    fun nextStart_daily_rollsToTomorrowWhenPast() {
        val from = millis(2026, 12, 10, 9, 0)
        val next = TimeUtils.nextStart("08:00", ScheduleTask.REPEAT_DAILY, 0, from)
        assertEquals(millis(2026, 12, 11, 8, 0), next)
    }

    @Test
    fun nextStart_once_returnsNullWhenPast() {
        val from = millis(2026, 12, 10, 9, 0)
        assertNull(TimeUtils.nextStart("08:00", ScheduleTask.REPEAT_ONCE, 0, from))
    }

    @Test
    fun nextStart_weekdays_skipsWeekend() {
        // 2026-12-12 是周六
        val from = millis(2026, 12, 12, 6, 0)
        val next = TimeUtils.nextStart("08:00", ScheduleTask.REPEAT_WEEKDAYS, 0, from)
        assertEquals(millis(2026, 12, 14, 8, 0), next)
    }

    @Test
    fun nextStart_custom_usesMask() {
        // 只选周日（bit6）
        val from = millis(2026, 12, 10, 6, 0)
        val next = TimeUtils.nextStart("08:00", ScheduleTask.REPEAT_CUSTOM, TimeUtils.DAY_SUN, from)
        assertEquals(millis(2026, 12, 13, 8, 0), next)
    }

    @Test
    fun stopAfter_handlesCrossDay() {
        val start = millis(2026, 12, 10, 23, 0)
        val stop = TimeUtils.stopAfter(start, "01:00")
        assertEquals(millis(2026, 12, 11, 1, 0), stop)
    }

    @Test
    fun parseTime_rejectsInvalid() {
        assertNull(TimeUtils.parseTime("24:00"))
        assertNull(TimeUtils.parseTime("08:60"))
        assertNull(TimeUtils.parseTime("abc"))
        assertEquals(8 to 0, TimeUtils.parseTime("08:00"))
    }

    @Test
    fun describeCustomDays_formatsChinese() {
        val mask = TimeUtils.DAY_MON or TimeUtils.DAY_WED
        assertEquals("周一、周三", TimeUtils.describeCustomDays(mask))
    }
}
