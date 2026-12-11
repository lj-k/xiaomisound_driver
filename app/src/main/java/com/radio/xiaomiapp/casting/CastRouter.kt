package com.radio.xiaomiapp.casting

/**
 * 统一投放路由：根据协议把设备交给对应控制器。
 * 目前 DLNA/系统妙播/蓝牙可用；AirPlay、本地 MiPlay 发送端待接入。
 * 版本：0.1.6
 */
sealed interface CastRoute {
    data class Dlna(
        val controlUrl: String,
        val renderingControlUrl: String?
    ) : CastRoute

    data object SystemMiPlay : CastRoute

    data object Bluetooth : CastRoute

    data class Unsupported(val reason: String) : CastRoute
}

object CastRouter {

    fun route(device: CastDevice): CastRoute = when (device.protocol) {
        CastProtocol.DLNA -> {
            val controlUrl = device.controlUrl
            if (controlUrl.isNullOrBlank()) {
                CastRoute.Unsupported("该 DLNA 设备缺少控制地址")
            } else {
                CastRoute.Dlna(controlUrl, device.renderingControlUrl)
            }
        }

        CastProtocol.SYSTEM_MIPLAY -> CastRoute.SystemMiPlay

        CastProtocol.BLUETOOTH -> CastRoute.Bluetooth

        CastProtocol.AIRPLAY -> CastRoute.Unsupported(
            device.reason ?: "该设备仅提供 AirPlay，当前版本暂未实现 AirPlay 发送"
        )

        CastProtocol.MIIO -> CastRoute.Unsupported(
            device.reason ?: "仅发现小米妙播/MiIO 服务，请使用系统小米妙播或蓝牙"
        )

        CastProtocol.MIXPLAY -> CastRoute.Unsupported(
            device.reason ?: "MiXPlay 网关未配置"
        )
    }
}
