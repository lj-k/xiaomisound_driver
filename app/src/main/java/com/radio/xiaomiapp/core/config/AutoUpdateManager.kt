package com.radio.xiaomiapp.core.config

import android.content.Context
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.sources.RadioBrowserApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 每日自动更新电台源（后台低优先级，失败不影响启动）
 * 版本：0.1.0
 */
class AutoUpdateManager(private val context: Context) {

    companion object {
        private const val TAG = "AutoUpdate"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshIfDueAsync() {
        val config = SiteConfigStore(context)
        if (!config.isDue()) return
        val app = context.applicationContext as RadioApplication
        scope.launch {
            runCatching {
                AppLog.i(TAG, "开始每日自动更新电台源")
                var inserted = 0

                // 首屏优先：中文热门；库内为空时再补充站点快照
                val chinese = RadioBrowserApi().search(
                    RadioBrowserApi.Query(countryCode = "CN", language = "chinese", limit = 300)
                )
                inserted += app.stationRepository.importDrafts(chinese).inserted

                if (app.stationRepository.count() < 200) {
                    app.providerRegistry.providers
                        .filter { it.id != "radio_browser" && config.isEnabled(it.id) }
                        .forEach { provider ->
                            val result = runCatching { provider.fetch() }.getOrNull() ?: return@forEach
                            val count = app.stationRepository.importDrafts(result.stations).inserted
                            inserted += count
                            config.setLastResult(provider.id, "自动更新：${result.message ?: ""}，新增 $count")
                        }
                }

                config.lastSyncAt = System.currentTimeMillis()
                AppLog.i(TAG, "自动更新完成，新增 $inserted 个电台")
            }.onFailure {
                AppLog.w(TAG, "自动更新失败: ${it.message}")
            }
        }
    }
}
