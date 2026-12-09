package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 小米 IoT 音箱设备实体。
 * 连接通过 UDP 54321 端口，使用 MiIO 协议。
 */
@Entity(
    tableName = "speaker_devices",
    indices = [
        Index(value = ["ipAddress"], unique = true),
        Index(value = ["macAddress"], unique = true)
    ]
)
data class SpeakerDevice(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 设备显示名 */
    val name: String,

    /** 型号代号，如 "xiaomi.lx01" */
    val model: String? = null,

    /** 局域网 IP 地址 */
    val ipAddress: String,

    /** MiIO 协议端口，固定 54321 */
    val port: Int = 54321,

    /** 设备 token（从设备握手 hello 包获得） */
    val token: String,

    /** MAC 地址 */
    val macAddress: String? = null,

    /** 在线状态 */
    val isOnline: Boolean = true,

    /** 是否默认输出设备 */
    val isDefault: Boolean = false,

    /** 发现方式：discovered / manual */
    val discoveredBy: String = DISCOVERED_AUTO,

    /** 用户备注 */
    val note: String? = null,

    val createdAt: Long = System.currentTimeMillis(),
    val lastConnectedAt: Long? = null
) {
    companion object {
        const val DISCOVERED_AUTO = "discovered"
        const val DISCOVERED_MANUAL = "manual"
    }
}
