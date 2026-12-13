package com.radio.xiaomiapp.core.model

/**
 * 播放输出目标：单个设备 + 该设备要播放的声道。
 * deviceId=null 表示手机本地；channels 支持原始立体声、仅左、仅右、左右混合。
 * 版本：0.01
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

data class OutputTarget(
    val deviceId: Long? = null,
    val channels: ChannelMode = ChannelMode.STEREO
) {
    val isLocal: Boolean get() = deviceId == null

    fun spec(): String = "${deviceId ?: LOCAL_ID}:${channels.id}"

    companion object {
        const val LOCAL_ID = -1L
        const val MAX_OUTPUTS = 8
        private const val ITEM_SEPARATOR = ";"
        private const val FIELD_SEPARATOR = ":"

        /** 序列化为 `设备ID:声道;设备ID:声道`，用于 Intent 与定时任务持久化 */
        fun encode(targets: List<OutputTarget>): String = targets
            .distinctBy { it.deviceId }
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
                    OutputTarget(id.takeIf { it > 0 }, channels)
                }
                .distinctBy { it.deviceId }
                .take(MAX_OUTPUTS)
        }

        /** 单选设备（兼容旧版 speakerId） */
        fun single(deviceId: Long?, channels: ChannelMode = ChannelMode.STEREO): List<OutputTarget> =
            listOf(OutputTarget(deviceId, channels))
    }
}
