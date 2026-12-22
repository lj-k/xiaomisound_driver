package com.radio.xiaomiapp.player

import android.content.Context
import com.radio.xiaomiapp.core.model.OutputTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 当前“现场输出”选择：播放链路与两个页面共用的唯一真源。
 *
 * 两类写入者：
 * 1. 用户在“输出”页手动选择 → [Origin.MANUAL]
 * 2. 定时任务到点触发 → [Origin.SCHEDULE]，用任务配置覆盖现场选择
 *
 * 通过 [selection] 暴露 StateFlow，播放页与输出页订阅同一数据，
 * 任何一处修改都会立即同步到另一处。
 * 版本：0.02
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

    private val _selection = MutableStateFlow<List<OutputTarget>>(emptyList())

    /** 现场选择；播放页与输出页都订阅它 */
    val selection: StateFlow<List<OutputTarget>> = _selection.asStateFlow()

    private var loaded = false

    /** 首次访问时从磁盘载入（含 0.4.0 数据迁移） */
    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        _selection.value = readFromPrefs(context)
    }

    /** 读取现场输出；为空时回退到 0.4.0 的历史配置并完成迁移 */
    fun outputs(context: Context): List<OutputTarget> {
        ensureLoaded(context)
        return _selection.value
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
     * 写入现场输出，返回规范化后的结果，并同步通知订阅者。
     * 内容未变化时只刷新来源，不递增 revision。
     */
    @Synchronized
    fun set(
        context: Context,
        targets: List<OutputTarget>,
        origin: Origin = Origin.MANUAL
    ): List<OutputTarget> {
        val normalized = normalize(targets)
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
        loaded = true
        _selection.value = normalized
        return normalized
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OUTPUTS)
            .remove(KEY_REVISION)
            .remove(KEY_ORIGIN)
            .apply()
        loaded = true
        _selection.value = emptyList()
    }

    private fun readFromPrefs(context: Context): List<OutputTarget> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = OutputTarget.decode(prefs.getString(KEY_OUTPUTS, null))
        if (current.isNotEmpty()) return normalize(current)

        val legacy = OutputTarget.decode(prefs.getString(KEY_LEGACY_OUTPUTS, null))
        if (legacy.isNotEmpty()) return set(context, legacy, Origin.MANUAL)

        val deviceId = prefs.getLong(KEY_LEGACY_DEVICE, UNSET)
        if (deviceId == UNSET) return emptyList()
        return set(context, OutputTarget.single(deviceId.takeIf { it > 0 }), Origin.MANUAL)
    }

    private fun normalize(targets: List<OutputTarget>): List<OutputTarget> = targets
        .distinctBy { it.key() }
        .take(OutputTarget.MAX_OUTPUTS)
        .ifEmpty { OutputTarget.single(null) }
}
