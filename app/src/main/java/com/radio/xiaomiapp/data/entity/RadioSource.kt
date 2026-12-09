package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 网络电台源实体。
 * 存储用户添加或从 Radio Browser API 拉取的电台。
 */
@Entity(
    tableName = "radio_sources",
    indices = [
        Index(value = ["streamUrl"], unique = false),
        Index(value = ["category"]),
        Index(value = ["isFavorite"])
    ]
)
data class RadioSource(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 电台名称 */
    val name: String,

    /** 流媒体 URL（.m3u/.aac/.mp3 等） */
    val streamUrl: String,

    /** 描述信息 */
    val description: String? = null,

    /** 官方网站 */
    val website: String? = null,

    /** 台标 URL */
    val iconUrl: String? = null,

    /** 分类：新闻/音乐/音乐-古典/财经 等 */
    val category: String? = null,

    /** 主语言 */
    val language: String? = null,

    /** 国家/地区 */
    val country: String? = null,

    /** 来源：manual / radiobrowser / playlist */
    val source: String = SOURCE_MANUAL,

    /** 是否收藏 */
    val isFavorite: Boolean = false,

    /** 连接状态：UNTESTED / CONNECTABLE / UNCONNECTABLE */
    val connectionStatus: String = STATUS_UNTESTED,

    /** 最近一次检查的时间戳（毫秒） */
    val lastCheckedAt: Long? = null,

    /** 最近一次播放的时间戳 */
    val lastPlayedAt: Long? = null,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        // --- 连接状态 ---
        const val STATUS_UNTESTED = "UNTESTED"
        const val STATUS_CONNECTABLE = "CONNECTABLE"
        const val STATUS_UNCONNECTABLE = "UNCONNECTABLE"

        // --- 来源标识 ---
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_RADIOBROWSER = "radiobrowser"
        const val SOURCE_PLAYLIST = "playlist"
    }

    val isConnectable: Boolean
        get() = connectionStatus == STATUS_CONNECTABLE
}
