package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 定时播放任务实体。
 * 控制 AlarmManager.setAlarmClock 调度，支持多种重复模式。
 */
@Entity(
    tableName = "schedule_tasks",
    indices = [Index(value = ["isEnabled"])]
)
data class ScheduleTask(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 任务名称，如 "早新闻" */
    val name: String,

    /** 关联的电台源 ID */
    val sourceId: Long,

    /** 关联的音箱设备 ID；为 null 表示本地播放 */
    val speakerId: Long? = null,

    /** HH:mm 格式开始时间字符串 */
    val startTime: String,

    /** HH:mm 格式停止时间字符串 */
    val stopTime: String,

    /** 重复模式常量，见 Companion */
    val repeatMode: String = REPEAT_DAILY,

    /** 自定义星期位掩码（周一=1，周二=2 ... 周日=64） */
    val customDays: Int = 0,

    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val REPEAT_ONCE = "ONCE"
        const val REPEAT_DAILY = "DAILY"
        const val REPEAT_WEEKDAYS = "WEEKDAYS"
        const val REPEAT_WEEKENDS = "WEEKENDS"
        const val REPEAT_CUSTOM = "CUSTOM"

        /** 所有模式常量数组，便于 spinner */
        val ALL_MODES = arrayOf(
            REPEAT_ONCE,
            REPEAT_DAILY,
            REPEAT_WEEKDAYS,
            REPEAT_WEEKENDS,
            REPEAT_CUSTOM
        )
    }
}
