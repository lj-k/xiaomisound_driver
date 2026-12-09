package com.radio.xiaomiapp.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 小爱音箱设备实体
 * version: 0.0.1
 */
@Entity(tableName = "speaker_devices")
data class SpeakerDevice(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** 设备名称 */
    val name: String,

    /** 设备型号 */
    val model: String? = null,

    /** 设备IP地址 */
    val ipAddress: String,

    /** 设备端口 (通常54321) */
    val port: Int = 54321,

    /** 设备Token (MiIO协议认证) */
    val token: String,

    /** MAC地址 */
    val macAddress: String? = null,

    /** 是否在线 */
    val isOnline: Boolean = true,

    /** 是否默认播放设备 */
    val isDefault: Boolean = false,

    /** 连接来源: discovered, manual */
    val discoveredBy: String = "discovered",

    /** 备注 */
    val note: String? = null,

    /** 添加时间 */
    val createdAt: Long = System.currentTimeMillis(),

    /** 最后连接时间 */
    val lastConnectedAt: Long? = null
)
