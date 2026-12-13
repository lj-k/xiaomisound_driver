package com.radio.xiaomiapp.core.model

/**
 * 播放输出目标：单个设备 + 该设备要播放的声道。
 * deviceId=null 表示手机本机，由 localRoute 区分扬声器/听筒/蓝牙。
 * 版本：0.02
 */
enum class ChannelMode(val id: String, val label: String) {
    STEREO("stereo", "原始立体声"),
    LEFT("left", "仅左声道"),
    RIGHT("right", "仅右声道"),
    MIX("mix", "左右混合");

    companion object {
        fun from(value: String?): ChannelMode =
            entries.firstOrNull { it.id.equals(value?.trim(), true) } ?: STEREO
    }
}

/** 手机本机的音频路由；三者互斥 */
enum class LocalRoute(val label: String) {
    SPEAKER("手机扬声器"),
    EARPIECE("手机听筒"),
    BLUETOOTH("蓝牙输出")
}

data class OutputTarget(
    val deviceId: Long? = null,
    val channels: ChannelMode = ChannelMode.STEREO,
    val localRoute: LocalRoute = LocalRoute.SPEAKER
) {
    val isLocal: Boolean get() = deviceId == null

    /** 去重键：本机按路由区分 */
    fun key(): Any = deviceId ?: localRoute

    fun spec(): String {
        val id = deviceId ?: when (localRoute) {
            LocalRoute.SPEAKER -> LOCAL_ID
            LocalRoute.EARPIECE -> EARPIECE_ID
            LocalRoute.BLUETOOTH -> BLUETOOTH_ID
        }
        return "$id:${channels.id}"
    }

    companion object {
        const val LOCAL_ID = -1L
        const val EARPIECE_ID = -2L
        const val BLUETOOTH_ID = -3L
        const val MAX_OUTPUTS = 8
        private const val ITEM_SEPARATOR = ";"
        private const val FIELD_SEPARATOR = ":"

        /** 序列化为 `设备ID:声道;设备ID:声道`，用于 Intent 与定时任务持久化 */
        fun encode(targets: List<OutputTarget>): String = targets
            .distinctBy { it.key() }
            .take(MAX_OUTPUTS)
            .joinToString(ITEM_SEPARATOR) { it.spec() }

        /** 解析序列化结果；空串表示未配置 */
        fun decode(spec: String?): List<OutputTarget> {
            if (spec.isNullOrBlank()) return emptyList()
            return spec.split(ITEM_SEPARATOR)
                .mapNotNull { item ->
                    val text = item.trim()
                    if (text.isEmpty()) return@mapNotNull null
                    val field = text.split(FIELD_SEPARATOR, limit = 2)
                    val id = field.firstOrNull()?.toLongOrNull() ?: return@mapNotNull null
                    val channels = ChannelMode.from(field.getOrNull(1))
                    val route = when (id) {
                        EARPIECE_ID -> LocalRoute.EARPIECE
                        BLUETOOTH_ID -> LocalRoute.BLUETOOTH
                        else -> LocalRoute.SPEAKER
                    }
                    OutputTarget(id.takeIf { it > 0 }, channels, route)
                }
                .distinctBy { it.key() }
                .take(MAX_OUTPUTS)
        }

        /** 单选设备（兼容旧版 speakerId） */
        fun single(
            deviceId: Long?,
            channels: ChannelMode = ChannelMode.STEREO,
            localRoute: LocalRoute = LocalRoute.SPEAKER
        ): List<OutputTarget> = listOf(OutputTarget(deviceId, channels, localRoute))
    }
}
