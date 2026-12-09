package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 网络收音机音频源实体
 * version: 0.0.1
 */
@Entity(tableName = "radio_sources")
data class RadioSource(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 电台名称 */
    val name: String,

    /** 音频流URL (支持多种格式: m3u, mp3, aac, pls) */
    val streamUrl: String,

    /** 电台描述 */
    val description: String? = null,

    /** 电台网站 */
    val website: String? = null,

    /** 电台图标URL */
    val iconUrl: String? = null,

    /** 分类标签 (如: 新闻, 音乐, 体育, 国际等) */
    val category: String? = null,

    /** 语言 */
    val language: String? = null,

    /** 国家/地区 */
    val country: String? = null,

    /** 来源: manual, radio_browser, shoutcast, open_directory, etc. */
    val source: String = "manual",

    /** 是否收藏 */
    val isFavorite: Boolean = false,

    /** 连接状态: UNTESTED, CONNECTABLE, UNCONNECTABLE */
    val connectionStatus: String = "UNTESTED",

    /** 上次检测时间戳 */
    val lastCheckedAt: Long? = null,

    /** 上次播放时间戳 */
    val lastPlayedAt: Long? = null,

    /** 添加时间 */
    val createdAt: Long = System.currentTimeMillis(),

    /** 更新时间 */
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_UNTESTED = "UNTESTED"
        const val STATUS_CONNECTABLE = "CONNECTABLE"
        const val STATUS_UNCONNECTABLE = "UNCONNECTABLE"

        const val SOURCE_MANUAL = "manual"
        const val SOURCE_RADIO_BROWSER = "radio_browser"
        const val SOURCE_SHOUTCAST = "shoutcast"
        const val SOURCE_OPEN_DIRECTORY = "open_directory"
    }
}
