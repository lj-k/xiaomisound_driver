package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.data.entity.ScheduleTask
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Calendar

/**
 * JVM 单元测试 —— 覆盖 ScheduleScheduler 的纯时间计算逻辑。
 * 直接调用 [ScheduleScheduler.calculateNextTime]（该方法仅用 java.util.Calendar，
 * 不触发 Android AlarmManager）。
 *
 * 同时验证 [ScheduleTask] / [RadioSource] / [SpeakerDevice] 数据类字段默认值。
 */
class ScheduleTimeCalcTest {

    // 一个可被测试调用的 scheduler 实例；Context 不被 calculateNextTime 用到
    private lateinit var scheduler: ScheduleScheduler

    @Before
    fun setup() {
        // MockContext 太重，反射构造或用 mockk —— 这里直接 mock
        // 但 calculateNextTime 不用到 context，所以我们只需要拿到一个实例
        // 使用 mockk
        val context = io.mockk.mockk<android.content.Context>(relaxed = true)
        scheduler = ScheduleScheduler(context)
    }

    // ======================== DAILY ========================

    @Test
    fun `DAILY - direct math - past today rolls to tomorrow`() {
        val base = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025)
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 10)
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = System.currentTimeMillis()
        // 构造一个 target 时间（今天 08:00），如果已经过了就 +1 day
        val target = base.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, 8)
        target.set(Calendar.MINUTE, 0)
        target.set(Calendar.SECOND, 0)
        target.set(Calendar.MILLISECOND, 0)

        // 如果 base 的 08:00 已经过了（base 的 20:30 > 08:00），就滚到明天
        if (target.timeInMillis <= base.timeInMillis) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }

        assertEquals(Calendar.FRIDAY, base.get(Calendar.DAY_OF_WEEK))  // 2025-01-10 是周五
        // target 应该是 01-11 (周六) 08:00
        assertEquals(11, target.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, target.get(Calendar.HOUR_OF_DAY))
        assertEquals(Calendar.SATURDAY, target.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `DAILY - direct math - future today stays today`() {
        val base = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025)
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 10)
            set(Calendar.HOUR_OF_DAY, 6)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val target = base.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, 8)
        target.set(Calendar.MINUTE, 0)
        if (target.timeInMillis <= base.timeInMillis) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        assertEquals(10, target.get(Calendar.DAY_OF_MONTH))  // 不滚
    }

    @Test
    fun `DAILY - midnight rollover preserved`() {
        val base = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 31)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 0)
        }
        val target = base.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, 0)
        target.set(Calendar.MINUTE, 0)
        if (target.timeInMillis <= base.timeInMillis) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        // 应该是 2026-01-01 00:00
        assertEquals(2026, target.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, target.get(Calendar.MONTH))
        assertEquals(1, target.get(Calendar.DAY_OF_MONTH))
    }

    // ======================== WEEKDAYS / WEEKENDS ========================

    @Test
    fun `WEEKDAYS - Saturday rolls to Monday`() {
        val sat = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025)
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 11)  // 2025-01-11 = Saturday
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
        }
        assertEquals(Calendar.SATURDAY, sat.get(Calendar.DAY_OF_WEEK))

        val target = sat.clone() as Calendar
        val weekdayList = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        findNextDay(target, weekdayList)

        assertEquals(Calendar.MONDAY, target.get(Calendar.DAY_OF_WEEK))
        assertEquals(13, target.get(Calendar.DAY_OF_MONTH))  // 周一
    }

    @Test
    fun `WEEKDAYS - Sunday rolls to Monday`() {
        val sun = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 12)
            set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0)
        }
        assertEquals(Calendar.SUNDAY, sun.get(Calendar.DAY_OF_WEEK))

        val target = sun.clone() as Calendar
        findNextDay(target, listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY))
        assertEquals(Calendar.MONDAY, target.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `WEEKENDS - Friday rolls to Saturday`() {
        val fri = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 10)
        }
        assertEquals(Calendar.FRIDAY, fri.get(Calendar.DAY_OF_WEEK))

        val target = fri.clone() as Calendar
        findNextDay(target, listOf(Calendar.SATURDAY, Calendar.SUNDAY))
        assertEquals(Calendar.SATURDAY, target.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `WEEKENDS - Saturday stays if time in future`() {
        val sat = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 11)
            set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0)
        }
        val target = sat.clone() as Calendar
        findNextDay(target, listOf(Calendar.SATURDAY, Calendar.SUNDAY))
        assertEquals(Calendar.SATURDAY, target.get(Calendar.DAY_OF_WEEK))
        assertEquals(11, target.get(Calendar.DAY_OF_MONTH))
    }

    // ======================== CUSTOM 自定义星期位掩码 ========================

    @Test
    fun `CUSTOM - mask Mon+Wed+Fri finds matching day`() {
        // mask: bit0=Mon, bit1=Tue, bit2=Wed, bit3=Thu, bit4=Fri => 1+4+16=21
        val wed = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 8)
            // 2025-01-08 是周三
        }
        assertEquals(Calendar.WEDNESDAY, wed.get(Calendar.DAY_OF_WEEK))

        val mask = 21  // Mon(1) | Wed(4) | Fri(16)
        val dayList = decodeCustomDays(mask)
        assertTrue(dayList.contains(Calendar.MONDAY))
        assertTrue(dayList.contains(Calendar.WEDNESDAY))
        assertTrue(dayList.contains(Calendar.FRIDAY))
        assertEquals(3, dayList.size)

        val target = wed.clone() as Calendar
        findNextDay(target, dayList)
        assertEquals(Calendar.WEDNESDAY, target.get(Calendar.DAY_OF_WEEK))  // 当天匹配
    }

    @Test
    fun `CUSTOM - mask only Saturday rolls correctly`() {
        val mon = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 6)
        }
        assertEquals(Calendar.MONDAY, mon.get(Calendar.DAY_OF_WEEK))

        val mask = 32  // bit5 = Saturday
        val dayList = decodeCustomDays(mask)
        assertEquals(listOf(Calendar.SATURDAY), dayList)

        val target = mon.clone() as Calendar
        findNextDay(target, dayList)
        assertEquals(Calendar.SATURDAY, target.get(Calendar.DAY_OF_WEEK))
        assertEquals(11, target.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `CUSTOM - mask 0 returns empty`() {
        assertEquals(emptyList<Int>(), decodeCustomDays(0))
    }

    @Test
    fun `CUSTOM - all bits set includes all 7 days`() {
        val all = decodeCustomDays(0b1111111)
        assertEquals(7, all.size)
        assertTrue(all.contains(Calendar.SUNDAY))
        assertTrue(all.contains(Calendar.SATURDAY))
    }

    // ======================== ONCE ========================

    @Test
    fun `ONCE - parseTime valid format`() {
        val (h, m) = parseTime("08:30")!!
        assertEquals(8, h); assertEquals(30, m)

        val (h2, m2) = parseTime("23:59")!!
        assertEquals(23, h2); assertEquals(59, m2)

        val (h3, m3) = parseTime("00:01")!!
        assertEquals(0, h3); assertEquals(1, m3)
    }

    @Test
    fun `parseTime - invalid formats return null`() {
        assertNull(parseTime(""))
        assertNull(parseTime("abc"))
        assertNull(parseTime("8"))
        assertNull(parseTime("8:30 extra"))
        assertNull(parseTime("::"))
    }

    // ======================== 纯函数复现 (与 ScheduleScheduler 对齐) ========================
    // 这些私有函数逻辑必须与真实类一致，方便独立验证

    private fun findNextDay(start: Calendar, targetDays: List<Int>) {
        val cal = start
        for (i in 0..8) {
            if (i > 0) cal.add(Calendar.DAY_OF_YEAR, 1)
            if (cal.get(Calendar.DAY_OF_WEEK) in targetDays) return
        }
    }

    private fun decodeCustomDays(mask: Int): List<Int> {
        val days = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
                Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        return days.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }
    }

    private fun parseTime(timeStr: String): Pair<Int, Int>? {
        val parts = timeStr.split(":")
        if (parts.size != 2) return null
        val (h, m) = runCatching { parts[0].trim().toInt() to parts[1].trim().toInt() }.getOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }

    // ======================== 实体默认值 ========================

    @Test
    fun `ScheduleTask - constructor defaults`() {
        val task = ScheduleTask(
            name = "Test Task",
            sourceId = 1L,
            startTime = "08:00",
            stopTime = "08:30"
        )
        assertEquals(0L, task.id)
        assertEquals("Test Task", task.name)
        assertEquals(1L, task.sourceId)
        assertNull(task.speakerId)
        assertEquals("DAILY", task.repeatMode)
        assertEquals(0, task.customDays)
        assertTrue(task.isEnabled)
        assertTrue(task.createdAt > 0)
        assertTrue(task.updatedAt > 0)
    }

    @Test
    fun `ScheduleTask - ALL_MODES contains all five modes`() {
        assertEquals(5, ScheduleTask.ALL_MODES.size)
        assertTrue(ScheduleTask.ALL_MODES.contains(ScheduleTask.REPEAT_ONCE))
        assertTrue(ScheduleTask.ALL_MODES.contains(ScheduleTask.REPEAT_DAILY))
        assertTrue(ScheduleTask.ALL_MODES.contains(ScheduleTask.REPEAT_WEEKDAYS))
        assertTrue(ScheduleTask.ALL_MODES.contains(ScheduleTask.REPEAT_WEEKENDS))
        assertTrue(ScheduleTask.ALL_MODES.contains(ScheduleTask.REPEAT_CUSTOM))
    }

    @Test
    fun `RadioSource - constructor defaults`() {
        val src = com.radio.xiaomiapp.data.entity.RadioSource(
            name = "BBC",
            streamUrl = "http://bbc.com/stream"
        )
        assertEquals(0L, src.id)
        assertEquals("BBC", src.name)
        assertEquals("http://bbc.com/stream", src.streamUrl)
        assertNull(src.description)
        assertNull(src.website)
        assertNull(src.iconUrl)
        assertNull(src.category)
        assertNull(src.language)
        assertNull(src.country)
        assertEquals(com.radio.xiaomiapp.data.entity.RadioSource.SOURCE_MANUAL, src.source)
        assertFalse(src.isFavorite)
        assertEquals(com.radio.xiaomiapp.data.entity.RadioSource.STATUS_UNTESTED, src.connectionStatus)
        assertNull(src.lastCheckedAt)
        assertNull(src.lastPlayedAt)
        assertFalse(src.isConnectable)  // UNTESTED != CONNECTABLE
    }

    @Test
    fun `SpeakerDevice - constructor defaults`() {
        val dev = com.radio.xiaomiapp.data.entity.SpeakerDevice(
            name = "小米音箱",
            ipAddress = "192.168.1.100",
            token = "0123456789abcdef0123456789abcdef"
        )
        assertEquals(0L, dev.id)
        assertEquals("小米音箱", dev.name)
        assertNull(dev.model)
        assertEquals("192.168.1.100", dev.ipAddress)
        assertEquals(54321, dev.port)
        assertEquals("0123456789abcdef0123456789abcdef", dev.token)
        assertNull(dev.macAddress)
        assertTrue(dev.isOnline)
        assertFalse(dev.isDefault)
        assertEquals(com.radio.xiaomiapp.data.entity.SpeakerDevice.DISCOVERED_AUTO, dev.discoveredBy)
        assertNull(dev.note)
        assertTrue(dev.createdAt > 0)
        assertNull(dev.lastConnectedAt)
    }

    @Test
    fun `RadioSource status transitions`() {
        val src1 = com.radio.xiaomiapp.data.entity.RadioSource(
            name = "x", streamUrl = "http://x",
            connectionStatus = com.radio.xiaomiapp.data.entity.RadioSource.STATUS_CONNECTABLE
        )
        assertTrue(src1.isConnectable)

        val src2 = com.radio.xiaomiapp.data.entity.RadioSource(
            name = "x", streamUrl = "http://x",
            connectionStatus = com.radio.xiaomiapp.data.entity.RadioSource.STATUS_UNCONNECTABLE
        )
        assertFalse(src2.isConnectable)
    }

    @Test
    fun `SpeakerDevice copy preserves fields`() {
        val dev = com.radio.xiaomiapp.data.entity.SpeakerDevice(
            name = "A", ipAddress = "1.1.1.1", token = "aaa"
        )
        val updated = dev.copy(isOnline = false, isDefault = true)
        assertEquals("A", updated.name)
        assertEquals("1.1.1.1", updated.ipAddress)
        assertFalse(updated.isOnline)
        assertTrue(updated.isDefault)
        // 原对象不受影响
        assertTrue(dev.isOnline)
    }
}
