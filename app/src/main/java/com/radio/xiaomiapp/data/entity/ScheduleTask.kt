package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 定时播放任务实体
 * version: 0.0.1
 */
@Entity(tableName = "schedule_tasks")
data class ScheduleTask(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 任务名称 */
    val name: String,

    /** 关联的音频源ID */
    val sourceId: Long,

    /** 关联的音箱设备ID (null表示手机本地播放) */
    val speakerId: Long? = null,

    /** 开始时间 (HH:mm格式) */
    val startTime: String,

    /** 停止时间 (HH:mm格式) */
    val stopTime: String,

    /** 重复模式: ONCE, DAILY, WEEKDAYS, WEEKENDS, CUSTOM */
    val repeatMode: String = "DAILY",

    /** 自定义重复日期 (bitmask: 1=周一, 2=周二, ... 64=周日) */
    val customDays: Int = 0,

    /** 是否启用 */
    val isEnabled: Boolean = true,

    /** 创建时间 */
    val createdAt: Long = System.currentTimeMillis(),

    /** 更新时间 */
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val REPEAT_ONCE = "ONCE"
        const val REPEAT_DAILY = "DAILY"
        const val REPEAT_WEEKDAYS = "WEEKDAYS"
        const val REPEAT_WEEKENDS = "WEEKENDS"
        const val REPEAT_CUSTOM = "CUSTOM"
    }
}
