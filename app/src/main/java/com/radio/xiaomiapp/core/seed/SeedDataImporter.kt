package com.radio.xiaomiapp.core.seed

import android.content.Context
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.repository.RadioStationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.zip.GZIPInputStream

/**
 * 内置种子电台导入：首次启动或种子版本升级时，把 assets/seed_stations.json.gz
 * 合并进 Room。按流地址去重，保留用户收藏、播放记录与手动修改。
 * 版本：0.1.5
 */
object SeedDataImporter {

    private const val TAG = "SeedDataImporter"
    // AAPT 会把 assets 下的 .gz 解压并去掉扩展名，运行时优先读 .json
    private val ASSET_NAMES = listOf("seed_stations.json", "seed_stations.json.gz")
    private const val PREFS = "seed_data"
    private const val KEY_VERSION = "imported_version"

    suspend fun ensureImported(
        context: Context,
        repository: RadioStationRepository
    ): Int = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val payload = readPayload(context) ?: return@withContext 0
            val version = payload.optInt("version", 1)
            if (prefs.getInt(KEY_VERSION, 0) >= version) {
                return@withContext 0
            }
            val array = payload.optJSONArray("stations") ?: return@withContext 0
            val stations = ArrayList<RadioStation>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val url = item.optString("streamUrl").trim()
                val name = item.optString("name").trim()
                if (url.isEmpty() || name.isEmpty()) continue
                stations += RadioStation(
                    name = name.take(120),
                    streamUrl = url,
                    description = item.optStringOrNull("description"),
                    website = item.optStringOrNull("website"),
                    programUrl = item.optStringOrNull("programUrl"),
                    iconUrl = item.optStringOrNull("iconUrl"),
                    category = item.optStringOrNull("category"),
                    language = item.optStringOrNull("language"),
                    country = item.optStringOrNull("country"),
                    tags = item.optStringOrNull("tags"),
                    source = RadioStation.SOURCE_BUILTIN,
                    bitrate = item.optInt("bitrate", 0),
                    codec = item.optStringOrNull("codec"),
                    streamFormat = item.optStringOrNull("streamFormat")
                )
            }
            val inserted = repository.importSeed(stations)
            prefs.edit().putInt(KEY_VERSION, version).apply()
            AppLog.i(TAG, "内置种子 v$version 导入完成：新增 $inserted / ${stations.size}")
            inserted
        }.onFailure {
            AppLog.e(TAG, "内置种子导入失败", it)
            0
        }.getOrDefault(0)
    }

    private fun readPayload(context: Context): JSONObject? {
        for (name in ASSET_NAMES) {
            val json = runCatching {
                context.assets.open(name).use { input ->
                    val stream = if (name.endsWith(".gz")) GZIPInputStream(input) else input
                    stream.bufferedReader(Charsets.UTF_8).use { reader ->
                        JSONObject(reader.readText())
                    }
                }
            }.onFailure {
                AppLog.d(TAG, "读取 $name 失败: ${it.message}")
            }.getOrNull()
            if (json != null) return json
        }
        AppLog.e(TAG, "未找到内置种子 ${ASSET_NAMES.joinToString()}")
        return null
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
}
