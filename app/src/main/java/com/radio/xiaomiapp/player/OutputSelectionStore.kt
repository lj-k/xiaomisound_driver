package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 当前“现场输出”选择：播放链路读取输出设备的唯一真源。
 *
 * 只有一个地方存“现在该用哪些设备”，两类写入者：
 * 1. 用户在“输出”页手动选择 → [Origin.MANUAL]
 * 2. 定时任务到点触发 → [Origin.SCHEDULE]，用任务配置覆盖现场选择
 *
 * 播放页、输出页、列表点播、小组件都从这里读取，不再各自持有副本。
 * 版本：0.01
 */
object OutputSelectionStore {

    /** 本次选择的来源，仅用于日志与界面提示 */
    enum class Origin { MANUAL, SCHEDULE }

    private const val PREFS = "playback_output"
    private const val KEY_OUTPUTS = "current_outputs"
    private const val KEY_REVISION = "current_revision"
    private const val KEY_ORIGIN = "current_origin"

    /** 0.4.0 及以前的键，仅用于一次性迁移 */
    private const val KEY_LEGACY_OUTPUTS = "last_outputs"
    private const val KEY_LEGACY_DEVICE = "last_device_id"
    private const val UNSET = Long.MIN_VALUE

    /** 读取现场输出；为空时回退到 0.4.0 的历史配置并完成迁移 */
    fun outputs(context: Context): List<OutputTarget> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = OutputTarget.decode(prefs.getString(KEY_OUTPUTS, null))
        if (current.isNotEmpty()) return current

        val legacy = OutputTarget.decode(prefs.getString(KEY_LEGACY_OUTPUTS, null))
        if (legacy.isNotEmpty()) {
            set(context, legacy, Origin.MANUAL)
            return legacy
        }
        val deviceId = prefs.getLong(KEY_LEGACY_DEVICE, UNSET)
        if (deviceId == UNSET) return emptyList()
        val single = OutputTarget.single(deviceId.takeIf { it > 0 })
        set(context, single, Origin.MANUAL)
        return single
    }

    fun origin(context: Context): Origin {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ORIGIN, null)
        return runCatching { Origin.valueOf(name.orEmpty()) }.getOrDefault(Origin.MANUAL)
    }

    /** 每次内容变化递增；用于界面判断选择是否被替换 */
    fun revision(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_REVISION, 0L)

    /**
     * 写入现场输出，返回规范化后的结果。
     * 内容未变化时只刷新来源，不递增 revision。
     */
    fun set(
        context: Context,
        targets: List<OutputTarget>,
        origin: Origin = Origin.MANUAL
    ): List<OutputTarget> {
        val normalized = targets
            .distinctBy { it.key() }
            .take(OutputTarget.MAX_OUTPUTS)
            .ifEmpty { OutputTarget.single(null) }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = OutputTarget.decode(prefs.getString(KEY_OUTPUTS, null))
        val encoded = OutputTarget.encode(normalized)
        val same = OutputTarget.encode(previous) == encoded
        val revision = prefs.getLong(KEY_REVISION, 0L) + if (same) 0L else 1L
        prefs.edit()
            .putString(KEY_OUTPUTS, encoded)
            .putLong(KEY_REVISION, revision)
            .putString(KEY_ORIGIN, origin.name)
            // 同步回旧键，保证降级安装 0.4.0 时仍能读到同一份选择
            .putString(KEY_LEGACY_OUTPUTS, encoded)
            .putLong(KEY_LEGACY_DEVICE, normalized.firstOrNull { it.deviceId != null }?.deviceId ?: -1L)
            .apply()
        return normalized
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OUTPUTS)
            .remove(KEY_REVISION)
            .remove(KEY_ORIGIN)
            .apply()
    }
}
