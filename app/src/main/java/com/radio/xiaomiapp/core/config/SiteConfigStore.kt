package com.radio.xiaomiapp.core.config

import android.content.Context

/**
 * 站点配置（SharedPreferences，不落 Room）
 * 版本：0.1.0
 */
class SiteConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("site_config", Context.MODE_PRIVATE)

    var autoUpdate: Boolean
        get() = prefs.getBoolean("auto_update", true)
        set(value) = prefs.edit().putBoolean("auto_update", value).apply()

    var lastSyncAt: Long
        get() = prefs.getLong("last_sync_at", 0L)
        set(value) = prefs.edit().putLong("last_sync_at", value).apply()

    var lastVersionCode: Int
        get() = prefs.getInt("last_version_code", 0)
        set(value) = prefs.edit().putInt("last_version_code", value).apply()

    fun isEnabled(providerId: String): Boolean = prefs.getBoolean("enabled_$providerId", true)

    fun setEnabled(providerId: String, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_$providerId", enabled).apply()
    }

    fun lastResult(providerId: String): String? = prefs.getString("last_result_$providerId", null)

    fun setLastResult(providerId: String, result: String) {
        prefs.edit().putString("last_result_$providerId", result).apply()
    }

    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        autoUpdate && now - lastSyncAt > 24 * 60 * 60 * 1000L
}
