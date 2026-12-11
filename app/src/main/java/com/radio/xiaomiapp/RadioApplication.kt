package com.radio.xiaomiapp

import android.app.Application
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.config.AutoUpdateManager
import com.radio.xiaomiapp.core.seed.SeedDataImporter
import com.radio.xiaomiapp.data.AppDatabase
import com.radio.xiaomiapp.data.repository.RadioStationRepository
import com.radio.xiaomiapp.data.repository.ScheduleRepository
import com.radio.xiaomiapp.data.repository.SpeakerRepository
import com.radio.xiaomiapp.sources.SiteProviderRegistry
import com.radio.xiaomiapp.scheduler.ScheduleScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口与服务定位器
 * 0.2.0：启动后清理旧版本自动生成的电台介绍。
 * 版本：0.2.0
 */
class RadioApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set

    lateinit var stationRepository: RadioStationRepository
        private set

    lateinit var speakerRepository: SpeakerRepository
        private set

    lateinit var scheduleRepository: ScheduleRepository
        private set

    lateinit var providerRegistry: SiteProviderRegistry
        private set

    lateinit var scheduleScheduler: ScheduleScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.i("App", "启动 XiaomiRadio ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")

        database = AppDatabase.get(this)
        stationRepository = RadioStationRepository(database.radioStationDao(), database.scheduleTaskDao())
        speakerRepository = SpeakerRepository(database.speakerDeviceDao())
        scheduleRepository = ScheduleRepository(database.scheduleTaskDao())
        providerRegistry = SiteProviderRegistry()
        scheduleScheduler = ScheduleScheduler(this, scheduleRepository)
        scheduleScheduler.rescheduleAllAsync()
        AutoUpdateManager(this).refreshIfDueAsync()

        // 内置电台导入 + 一次性去重整理，均在 IO 线程执行，不阻塞启动
        appScope.launch {
            runCatching {
                SeedDataImporter.ensureImported(this@RadioApplication, stationRepository)
                val prefs = getSharedPreferences("library_maintenance", MODE_PRIVATE)
                if (!prefs.getBoolean("description_cleanup_v1_done", false)) {
                    val cleared = stationRepository.clearGeneratedDescriptions()
                    prefs.edit().putBoolean("description_cleanup_v1_done", true).apply()
                    AppLog.i("App", "已清理自动生成的电台介绍 $cleared 条")
                }
                if (!prefs.getBoolean("v1_done", false)) {
                    stationRepository.maintainLibrary()
                    prefs.edit().putBoolean("v1_done", true).apply()
                }
            }.onFailure { AppLog.e("App", "内置电台初始化失败", it) }
        }
    }
}
