package com.radio.xiaomiapp.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 定时播放任务（沿用旧表名与旧列名以支持无损升级）
 * 0.3.0：增加多输出设备与声道配置。
 * 0.4.0：增加音量渐进秒数（fadeInSeconds）。
 * 0.4.11：增加备用输出（backupOutputsSpec），主输出全部连不上时改用。
 * 版本：0.4.11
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

    val lastRunAt: Long? = null,

    /** 多输出设备与声道：`设备ID:声道;设备ID:声道`，空表示沿用 speakerId */
    val outputsSpec: String? = null,

    /** 音量渐进秒数：触发播放后从 0 线性升到任务音量，0 表示关闭 */
    @ColumnInfo(defaultValue = "0")
    val fadeInSeconds: Int = 0,

    /**
     * 备用输出：主输出一个都没连上时使用，格式与 outputsSpec 相同
     * `设备ID:声道;设备ID:声道`；NULL/空表示不启用备用输出
     */
    val backupOutputsSpec: String? = null
) {
    /** 兼容旧任务：没有 outputsSpec 时回退到单个 speakerId */
    fun outputTargets(): List<OutputTarget> =
        OutputTarget.decode(outputsSpec).ifEmpty { OutputTarget.single(speakerId) }

    /** 备用输出：空表示不启用（有意不回退 speakerId，避免旧字段污染备用语义） */
    fun backupOutputTargets(): List<OutputTarget> = OutputTarget.decode(backupOutputsSpec)

    companion object {
        const val REPEAT_ONCE = "ONCE"
        const val REPEAT_DAILY = "DAILY"
        const val REPEAT_WEEKDAYS = "WEEKDAYS"
        const val REPEAT_WEEKENDS = "WEEKENDS"
        const val REPEAT_CUSTOM = "CUSTOM"
    }
}
