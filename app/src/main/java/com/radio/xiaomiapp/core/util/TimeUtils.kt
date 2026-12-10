package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.ScheduleTask
import java.util.Calendar

/**
 * 定时时间计算工具
 * 版本：0.1.2
 */
object TimeUtils {

    /** 自定义重复位：bit0=周一 ... bit6=周日 */
    const val DAY_MON = 1 shl 0
    const val DAY_TUE = 1 shl 1
    const val DAY_WED = 1 shl 2
    const val DAY_THU = 1 shl 3
    const val DAY_FRI = 1 shl 4
    const val DAY_SAT = 1 shl 5
    const val DAY_SUN = 1 shl 6

    private val WEEKDAY_MASK = DAY_MON or DAY_TUE or DAY_WED or DAY_THU or DAY_FRI
    private val WEEKEND_MASK = DAY_SAT or DAY_SUN

    fun parseTime(value: String): Pair<Int, Int>? {
        val parts = value.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].trim().toIntOrNull() ?: return null
        val minute = parts[1].trim().toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    /** 计算下一次开始时间（毫秒），不会返回过去时间 */
    fun nextStart(
        startTime: String,
        repeatMode: String,
        customDays: Int,
        fromMillis: Long = System.currentTimeMillis()
    ): Long? {
        val (hour, minute) = parseTime(startTime) ?: return null
        val from = Calendar.getInstance().apply { timeInMillis = fromMillis }

        for (offset in 0..8) {
            val candidate = (from.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (!candidate.after(from)) {
                if (repeatMode == ScheduleTask.REPEAT_ONCE) return null
                continue
            }
            if (matchesRepeat(candidate, repeatMode, customDays)) {
                return candidate.timeInMillis
            }
        }
        return null
    }

    /** 根据开始时间计算对应的停止时间（支持跨天） */
    fun stopAfter(startMillis: Long, stopTime: String): Long? {
        val (hour, minute) = parseTime(stopTime) ?: return null
        val stop = Calendar.getInstance().apply {
            timeInMillis = startMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (stop.timeInMillis <= startMillis) {
            stop.add(Calendar.DAY_OF_YEAR, 1)
        }
        return stop.timeInMillis
    }

    private fun matchesRepeat(calendar: Calendar, repeatMode: String, customDays: Int): Boolean {
        val bit = dayBit(calendar)
        return when (repeatMode) {
            ScheduleTask.REPEAT_ONCE -> true
            ScheduleTask.REPEAT_DAILY -> true
            ScheduleTask.REPEAT_WEEKDAYS -> (WEEKDAY_MASK and bit) != 0
            ScheduleTask.REPEAT_WEEKENDS -> (WEEKEND_MASK and bit) != 0
            ScheduleTask.REPEAT_CUSTOM -> (customDays and bit) != 0
            else -> true
        }
    }

    fun dayBit(calendar: Calendar): Int = when (calendar.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> DAY_MON
        Calendar.TUESDAY -> DAY_TUE
        Calendar.WEDNESDAY -> DAY_WED
        Calendar.THURSDAY -> DAY_THU
        Calendar.FRIDAY -> DAY_FRI
        Calendar.SATURDAY -> DAY_SAT
        else -> DAY_SUN
    }

    fun describeRepeat(repeatMode: String, customDays: Int): String = when (repeatMode) {
        ScheduleTask.REPEAT_ONCE -> "仅一次"
        ScheduleTask.REPEAT_DAILY -> "每天"
        ScheduleTask.REPEAT_WEEKDAYS -> "工作日"
        ScheduleTask.REPEAT_WEEKENDS -> "周末"
        ScheduleTask.REPEAT_CUSTOM -> describeCustomDays(customDays)
        else -> repeatMode
    }

    fun describeCustomDays(mask: Int): String {
        if (mask == 0) return "未选择"
        val names = listOf("一", "二", "三", "四", "五", "六", "日")
        return names.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }
            .joinToString("、") { "周$it" }
    }

    fun formatDateTime(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance()
        val time = String.format(
            java.util.Locale.getDefault(),
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
        val sameDay = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
        val tomorrow = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrow.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
            tomorrow.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "今天 $time"
            isTomorrow -> "明天 $time"
            else -> String.format(
                java.util.Locale.getDefault(),
                "%d月%d日 %s",
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
                time
            )
        }
    }
}
