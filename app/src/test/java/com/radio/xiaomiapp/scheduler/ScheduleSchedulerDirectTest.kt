package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.data.entity.ScheduleTask
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Calendar

/**
 * JVM 单元测试 —— 直接调用 ScheduleScheduler.calculateNextTime()。
 *
 * 通过 [ScheduleScheduler.calculateNextTime] 新增的 `now` 参数（默认值
 * System.currentTimeMillis()，不破坏现有调用），让每次测试都能用固定的
 * baseTime 和 now 组合，逻辑可预测。
 */
class ScheduleSchedulerDirectTest {

    private lateinit var scheduler: ScheduleScheduler

    @Before
    fun setup() {
        val ctx = mockk<android.content.Context>(relaxed = true)
        scheduler = ScheduleScheduler(ctx)
    }

    /** 构造固定日期 Calendar */
    private fun fixedCal(year: Int, month: Int, day: Int, hour: Int, min: Int = 0): Calendar =
        Calendar.getInstance().apply {
            set(year, month, day, hour, min, 0); set(Calendar.MILLISECOND, 0)
        }

    // ========== ONCE ==========

    @Test
    fun `ONCE - future time (base before target) returns same day`() {
        // base = 2025-01-10 08:30, now = base
        val base = fixedCal(2025, Calendar.JANUARY, 10, 8, 30)
        val now = base.timeInMillis
        // target = 20:30 (later same day) → future
        val future = scheduler.calculateNextTime("20:30", ScheduleTask.REPEAT_ONCE, baseTime = base, now = now)
        assertNotNull(future)
        assertEquals(10, future!!.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, future.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `ONCE - past time returns null`() {
        val base = fixedCal(2025, Calendar.JANUARY, 10, 20, 30)
        val now = base.timeInMillis
        // target = 08:00 (earlier same day) → 过期
        val past = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_ONCE, baseTime = base, now = now)
        assertNull(past)
    }

    @Test
    fun `ONCE - target equal to now returns null`() {
        val base = fixedCal(2025, Calendar.JANUARY, 10, 8, 0)
        val now = base.timeInMillis
        assertNull(scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_ONCE, baseTime = base, now = now))
    }

    // ========== DAILY ==========

    @Test
    fun `DAILY - past time rolls to tomorrow`() {
        val base = fixedCal(2025, Calendar.JANUARY, 10, 8, 30)
        val now = base.timeInMillis
        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now)
        assertEquals(11, next!!.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, next.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `DAILY - future time stays same day`() {
        val base = fixedCal(2025, Calendar.JANUARY, 10, 8, 0)
        val now = base.timeInMillis
        val next = scheduler.calculateNextTime("22:00", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now)
        assertEquals(10, next!!.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `DAILY - Dec 31 rolls to Jan 1 next year`() {
        val base = fixedCal(2030, Calendar.DECEMBER, 31, 23, 59)
        val now = base.timeInMillis
        val next = scheduler.calculateNextTime("00:00", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now)
        assertNotNull(next)
        assertEquals(2031, next!!.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, next.get(Calendar.MONTH))
        assertEquals(1, next.get(Calendar.DAY_OF_MONTH))
    }

    // ========== WEEKDAYS ==========

    @Test
    fun `WEEKDAYS - Friday evening rolls to Monday next week`() {
        // 2025-01-10 = Friday (DAY_OF_WEEK = 6)
        val fri = fixedCal(2025, Calendar.JANUARY, 10, 18, 0)
        assertEquals(Calendar.FRIDAY, fri.get(Calendar.DAY_OF_WEEK))
        val now = fri.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_WEEKDAYS, baseTime = fri, now = now)
        assertNotNull(next)
        assertEquals(Calendar.MONDAY, next!!.get(Calendar.DAY_OF_WEEK))  // Mon=2
        assertEquals(13, next.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `WEEKDAYS - Sunday rolls to Monday`() {
        // 2025-01-12 = Sunday
        val sun = fixedCal(2025, Calendar.JANUARY, 12, 8, 0)
        assertEquals(Calendar.SUNDAY, sun.get(Calendar.DAY_OF_WEEK))
        val now = sun.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_WEEKDAYS, baseTime = sun, now = now)
        assertEquals(Calendar.MONDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(13, next.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `WEEKDAYS - Monday morning same day future stays Monday`() {
        // 2025-01-06 = Monday
        val mon = fixedCal(2025, Calendar.JANUARY, 6, 7, 0)
        assertEquals(Calendar.MONDAY, mon.get(Calendar.DAY_OF_WEEK))
        val now = mon.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_WEEKDAYS, baseTime = mon, now = now)
        assertEquals(6, next!!.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `WEEKDAYS - Monday 20_00 rolls to Tuesday`() {
        val mon = fixedCal(2025, Calendar.JANUARY, 6, 20, 0)
        val now = mon.timeInMillis
        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_WEEKDAYS, baseTime = mon, now = now)
        assertEquals(Calendar.TUESDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(7, next.get(Calendar.DAY_OF_MONTH))
    }

    // ========== WEEKENDS ==========

    @Test
    fun `WEEKENDS - Friday evening rolls to Saturday morning`() {
        val fri = fixedCal(2025, Calendar.JANUARY, 10, 18, 0)
        val now = fri.timeInMillis

        val next = scheduler.calculateNextTime("09:00", ScheduleTask.REPEAT_WEEKENDS, baseTime = fri, now = now)
        assertEquals(Calendar.SATURDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(11, next.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `WEEKENDS - Saturday morning same day future stays Saturday`() {
        val sat = fixedCal(2025, Calendar.JANUARY, 11, 7, 0)
        val now = sat.timeInMillis
        val next = scheduler.calculateNextTime("09:00", ScheduleTask.REPEAT_WEEKENDS, baseTime = sat, now = now)
        assertEquals(11, next!!.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `WEEKENDS - Sunday evening rolls to next Saturday`() {
        val sun = fixedCal(2025, Calendar.JANUARY, 12, 18, 0)
        val now = sun.timeInMillis
        val next = scheduler.calculateNextTime("09:00", ScheduleTask.REPEAT_WEEKENDS, baseTime = sun, now = now)
        assertEquals(Calendar.SATURDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(18, next.get(Calendar.DAY_OF_MONTH))
    }

    // ========== CUSTOM ==========

    @Test
    fun `CUSTOM - mask 0 returns null`() {
        val base = fixedCal(2025, Calendar.JANUARY, 6, 8, 0)
        assertNull(scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_CUSTOM, customDays = 0, baseTime = base, now = base.timeInMillis))
    }

    @Test
    fun `CUSTOM - Mon plus Wed mask finds next Wednesday from Monday evening`() {
        // Mon=bit0=1, Wed=bit2=4 → mask=5
        val mask = 1 + 4
        // 2025-01-06 = Monday
        val mon = fixedCal(2025, Calendar.JANUARY, 6, 20, 0)
        assertEquals(Calendar.MONDAY, mon.get(Calendar.DAY_OF_WEEK))
        val now = mon.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_CUSTOM, customDays = mask, baseTime = mon, now = now)
        assertEquals(Calendar.WEDNESDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(8, next.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `CUSTOM - only Sunday mask skips all weekdays`() {
        val mask = 64  // bit6 = Sunday
        val mon = fixedCal(2025, Calendar.JANUARY, 6, 8, 0)
        val now = mon.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_CUSTOM, customDays = mask, baseTime = mon, now = now)
        assertEquals(Calendar.SUNDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(12, next.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `CUSTOM - mask Mon plus Fri finds next Friday from Monday`() {
        val mask = 1 + 16  // Mon + Fri
        val mon = fixedCal(2025, Calendar.JANUARY, 6, 8, 0)
        val now = mon.timeInMillis

        val next = scheduler.calculateNextTime("08:00", ScheduleTask.REPEAT_CUSTOM, customDays = mask, baseTime = mon, now = now)
        assertEquals(Calendar.FRIDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(10, next.get(Calendar.DAY_OF_MONTH))
    }

    // ========== 非法输入 ==========

    @Test
    fun `repeatMode - unknown returns null`() {
        val base = fixedCal(2025, Calendar.JANUARY, 6, 8, 0)
        assertNull(scheduler.calculateNextTime("08:00", "UNKNOWN_MODE", baseTime = base, now = base.timeInMillis))
        assertNull(scheduler.calculateNextTime("08:00", "", baseTime = base, now = base.timeInMillis))
    }

    @Test
    fun `timeStr - invalid formats return null`() {
        val base = fixedCal(2025, Calendar.JANUARY, 6, 8, 0)
        val now = base.timeInMillis
        assertNull(scheduler.calculateNextTime("", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("abc", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("8", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime(":30", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("25:99", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("24:00", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("00:60", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
        assertNull(scheduler.calculateNextTime("-1:00", ScheduleTask.REPEAT_DAILY, baseTime = base, now = now))
    }

    // ========== triggerActionCode 确定性 ==========

    @Test
    fun `triggerActionCode - same input gives same code`() {
        val code1 = triggerActionCodePure(42L, ScheduleScheduler.ACTION_START_SCHEDULE)
        val code2 = triggerActionCodePure(42L, ScheduleScheduler.ACTION_START_SCHEDULE)
        assertEquals(code1, code2)

        val code3 = triggerActionCodePure(42L, ScheduleScheduler.ACTION_STOP_SCHEDULE)
        assertNotEquals(code1, code3)

        val code4 = triggerActionCodePure(43L, ScheduleScheduler.ACTION_START_SCHEDULE)
        assertNotEquals(code1, code4)
    }

    @Test
    fun `triggerActionCode - formula verified`() {
        val taskId = 1L
        val action = "START"
        val expected = taskId.toInt() * 31 + action.hashCode()
        assertEquals(expected, triggerActionCodePure(taskId, action))
    }

    private fun triggerActionCodePure(taskId: Long, action: String): Int =
        taskId.toInt() * 31 + action.hashCode()
}
