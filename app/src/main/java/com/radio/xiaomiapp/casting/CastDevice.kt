package com.radio.xiaomiapp.casting

/**
 * 统一投放设备模型：不同局域网协议最终都映射为该模型。
 * 版本：0.1.7
 */
data class CastDevice(
    val id: String,
    val name: String,
    val protocol: CastProtocol,
    val host: String? = null,
    val controlUrl: String? = null,
    val renderingControlUrl: String? = null,
    val canPlay: Boolean = false,
    val reason: String? = null,
    /** 是否为固定入口（系统妙播/蓝牙），不对应具体扫描设备 */
    val isVirtual: Boolean = false
) {
    val protocolLabel: String get() = protocol.label
}
