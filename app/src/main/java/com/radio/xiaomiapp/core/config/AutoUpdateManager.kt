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
 * 版本：0.1.4
 */
class AutoUpdateManager(private val context: Context) {

    companion object {
        private const val TAG = "AutoUpdate"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshIfDueAsync() {
        val config = SiteConfigStore(context)
        // 版本升级后强制刷新一次，确保新增的全球/多语言目录入库
        if (config.lastVersionCode != com.radio.xiaomiapp.BuildConfig.VERSION_CODE) {
            config.lastVersionCode = com.radio.xiaomiapp.BuildConfig.VERSION_CODE
            config.lastSyncAt = 0
        }
        if (!config.isDue()) return
        if (!UpdateGate.tryAcquire()) {
            AppLog.i(TAG, "已有更新任务在运行，跳过本次自动更新")
            return
        }
        val app = context.applicationContext as RadioApplication
        scope.launch {
            try {
                runCatching {
                    AppLog.i(TAG, "开始每日自动更新电台源")
                var inserted = 0

                // 中文 + 全球热门（每次只拉取 Top，多语言/多风格由手动“更新拉取音频源”补充）
                val api = RadioBrowserApi()
                inserted += app.stationRepository.importDrafts(
                    api.search(RadioBrowserApi.Query(countryCode = "CN", language = "chinese", limit = 300))
                ).inserted
                inserted += app.stationRepository.importDrafts(
                    api.search(RadioBrowserApi.Query(limit = 600))
                ).inserted

                // 开源目录：Icecast + SomaFM
                listOf("icecast", "somafm").forEach { id ->
                    val provider = app.providerRegistry.find(id) ?: return@forEach
                    val result = runCatching { provider.fetch() }.getOrNull() ?: return@forEach
                    val count = app.stationRepository.importDrafts(result.stations).inserted
                    inserted += count
                    config.setLastResult(id, "自动更新：${result.message ?: ""}，新增 $count")
                }

                // 库内较少时补充站点快照
                if (app.stationRepository.count() < 500) {
                    app.providerRegistry.providers
                        .filter { it.id in setOf("radiobunny", "fm365", "wangroyal", "pudone") }
                        .filter { config.isEnabled(it.id) }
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
            } finally {
                UpdateGate.release()
            }
        }
    }
}
