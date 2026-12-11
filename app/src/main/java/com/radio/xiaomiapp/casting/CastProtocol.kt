package com.radio.xiaomiapp.casting

/**
 * 统一投放协议枚举。
 * 0.1.6：用于统一设备发现、协议标识与路由；目前 DLNA/系统妙播/蓝牙可用，
 * AirPlay 与本地 MiPlay 发送端待接入。
 * 版本：0.1.7
 */
enum class CastProtocol(val label: String) {
    DLNA("DLNA"),
    AIRPLAY("AirPlay"),
    MIIO("小米妙播"),
    MIPLAY("小米妙播直连"),
    SYSTEM_MIPLAY("系统妙播"),
    BLUETOOTH("蓝牙"),
    MIXPLAY("MiXPlay")
}
