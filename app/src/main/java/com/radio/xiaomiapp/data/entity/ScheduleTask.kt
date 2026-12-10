package com.radio.xiaomiapp.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 定时播放任务（沿用旧表名与旧列名以支持无损升级）
 * 版本：0.1.5
 */
@Entity(tableName = "schedule_tasks")
data class ScheduleTask(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val name: String,

    val sourceId: Long,

    val speakerId: Long? = null,

    /** 开始时间 HH:mm */
    val startTime: String,

    /** 停止时间 HH:mm */
    val stopTime: String,

    val repeatMode: String = REPEAT_DAILY,

    /** bit0=周一 ... bit6=周日 */
    val customDays: Int = 0,

    val isEnabled: Boolean = true,

    val createdAt: Long = System.currentTimeMillis(),

    val updatedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(defaultValue = "50")
    val volume: Int = 50,

    /** 预缓冲分钟数：提前录制串流到本地，开始时间播放延迟音频 */
    @ColumnInfo(defaultValue = "2")
    val preloadMinutes: Int = 2,

    /** 最近执行结果说明 */
    val lastResult: String? = null,

    val lastRunAt: Long? = null
) {
    companion object {
        const val REPEAT_ONCE = "ONCE"
        const val REPEAT_DAILY = "DAILY"
        const val REPEAT_WEEKDAYS = "WEEKDAYS"
        const val REPEAT_WEEKENDS = "WEEKENDS"
        const val REPEAT_CUSTOM = "CUSTOM"
    }
}
