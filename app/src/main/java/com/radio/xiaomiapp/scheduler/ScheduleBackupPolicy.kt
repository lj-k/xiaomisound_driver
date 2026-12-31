package com.radio.xiaomiapp.scheduler

import com.radio.xiaomiapp.core.model.OutputTarget

/**
 * 定时任务备用输出选择策略（纯逻辑，无 Android 依赖，便于 JVM 单测）。
 * 只在“主输出一台都没连上”且“本次会话还没切换过”时切换，且只切一次。
 * 版本：0.01
 */
object ScheduleBackupPolicy {

    /**
     * 是否应该切换到备用输出：
     * startedCount<=0 表示本机/妙播/DLNA 一台都没建立成功；部分成功不切换，
     * 避免打断已经在出声的输出。fallbackAttempted 为本次会话已切换过的标记。
     */
    fun shouldSwitch(startedCount: Int, fallbackAttempted: Boolean): Boolean =
        startedCount <= 0 && !fallbackAttempted

    /**
     * 可用的备用输出：
     * 1. 去掉库里已不存在的设备（deviceId 不在 knownDeviceIds，本机 deviceId==null 不受限）；
     * 2. 去掉已在主输出试过的目标（按 OutputTarget.key 比较，本机按路由区分）；
     * 3. 去重并限制数量上限。
     */
    fun selectBackup(
        backup: List<OutputTarget>,
        attempted: List<OutputTarget>,
        knownDeviceIds: Set<Long>
    ): List<OutputTarget> {
        if (backup.isEmpty()) return emptyList()
        val tried = attempted.map { it.key() }.toHashSet()
        return backup
            .filter { target -> target.deviceId == null || target.deviceId in knownDeviceIds }
            .filter { it.key() !in tried }
            .distinctBy { it.key() }
            .take(OutputTarget.MAX_OUTPUTS)
    }

    /** 保存前校验：备用留空视为合法；非空时至少要有一项不与主输出重复 */
    fun hasUsableBackup(backup: List<OutputTarget>, primary: List<OutputTarget>): Boolean {
        if (backup.isEmpty()) return true
        val primaryKeys = primary.map { it.key() }.toHashSet()
        return backup.any { it.key() !in primaryKeys }
    }
}
