package com.radio.xiaomiapp.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 网络收音机电台实体（沿用旧表名与旧列名以支持无损升级）
 * 版本：0.1.5
 */
@Entity(
    tableName = "radio_sources",
    indices = [
        Index(value = ["streamUrl"], unique = true),
        Index(value = ["country"]),
        Index(value = ["language"]),
        Index(value = ["source"])
    ]
)
data class RadioStation(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val name: String,

    /** 音频流地址 */
    val streamUrl: String,

    val description: String? = null,

    val website: String? = null,

    /** 节目单/官网地址，播放时可自动刷新 */
    val programUrl: String? = null,

    val iconUrl: String? = null,

    /** 风格/分类 */
    val category: String? = null,

    val language: String? = null,

    /** 国家/地区 */
    val country: String? = null,

    /** 来源站点标识：manual/radio_browser/wangroyal/pudone/radiobunny/fm365/aifm */
    val source: String = SOURCE_MANUAL,

    val isFavorite: Boolean = false,

    /** UNTESTED / CONNECTABLE / UNCONNECTABLE / DETECTING */
    val connectionStatus: String = STATUS_UNTESTED,

    val lastCheckedAt: Long? = null,

    val lastPlayedAt: Long? = null,

    val createdAt: Long = System.currentTimeMillis(),

    val updatedAt: Long = System.currentTimeMillis(),

    /** 完整标签串（逗号分隔） */
    val tags: String? = null,

    /** MP3 / AAC / HLS 等 */
    val streamFormat: String? = null,

    @ColumnInfo(defaultValue = "0")
    val bitrate: Int = 0,

    val codec: String? = null,

    @ColumnInfo(defaultValue = "0")
    val playCount: Int = 0
) {
    companion object {
        const val STATUS_UNTESTED = "UNTESTED"
        const val STATUS_CONNECTABLE = "CONNECTABLE"
        const val STATUS_UNCONNECTABLE = "UNCONNECTABLE"
        const val STATUS_DETECTING = "DETECTING"

        const val SOURCE_MANUAL = "manual"
        const val SOURCE_BUILTIN = "builtin"
        const val SOURCE_RADIO_BROWSER = "radio_browser"
        const val SOURCE_WANGROYAL = "wangroyal"
        const val SOURCE_PUDONE = "pudone"
        const val SOURCE_RADIOBUNNY = "radiobunny"
        const val SOURCE_FM365 = "fm365"
        const val SOURCE_AIFM = "aifm"
    }
}
