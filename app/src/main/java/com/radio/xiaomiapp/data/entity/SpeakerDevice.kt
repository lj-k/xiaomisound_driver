package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 音箱设备实体（沿用旧表名与旧列名以支持无损升级）
 * 版本：0.1.7
 */
@Entity(
    tableName = "speaker_devices",
    indices = [Index(value = ["udn"], unique = true)]
)
data class SpeakerDevice(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val name: String,

    val model: String? = null,

    val ipAddress: String,

    /** 旧字段：MiIO端口，保留兼容 */
    val port: Int = 54321,

    /** 旧字段：可选Token，DLNA播放不需要 */
    val token: String = "",

    val macAddress: String? = null,

    val isOnline: Boolean = true,

    val isDefault: Boolean = false,

    val discoveredBy: String = "discovered",

    val note: String? = null,

    val createdAt: Long = System.currentTimeMillis(),

    val lastConnectedAt: Long? = null,

    /** DLNA AVTransport 控制地址 */
    val dlnaControlUrl: String? = null,

    /** DLNA RenderingControl 控制地址 */
    val dlnaRenderingControlUrl: String? = null,

    /** 设备描述地址 */
    val location: String? = null,

    /** UPnP UDN */
    val udn: String? = null,

    /** 能力标识：dlna/miio/airplay/miplay */
    val capabilities: String? = null,

    val lastSeenAt: Long? = null
) {
    val canCast: Boolean get() = !dlnaControlUrl.isNullOrBlank()

    /** 是否支持 MiPlay 私有协议直投（由 mDNS `_mi-connect`/`_lyra-mdns` 发现） */
    val supportsMiPlay: Boolean
        get() = capabilities?.split(',')?.any { it.trim().equals("miplay", true) } == true
}
