package com.radio.xiaomiapp

import android.app.Application
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.config.AutoUpdateManager
import com.radio.xiaomiapp.data.AppDatabase
import com.radio.xiaomiapp.data.repository.RadioStationRepository
import com.radio.xiaomiapp.data.repository.ScheduleRepository
import com.radio.xiaomiapp.data.repository.SpeakerRepository
import com.radio.xiaomiapp.sources.SiteProviderRegistry
import com.radio.xiaomiapp.scheduler.ScheduleScheduler

/**
 * 应用入口与服务定位器
 * 版本：0.1.0
 */
class RadioApplication : Application() {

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
        stationRepository = RadioStationRepository(database.radioStationDao())
        speakerRepository = SpeakerRepository(database.speakerDeviceDao())
        scheduleRepository = ScheduleRepository(database.scheduleTaskDao())
        providerRegistry = SiteProviderRegistry()
        scheduleScheduler = ScheduleScheduler(this, scheduleRepository)
        scheduleScheduler.rescheduleAllAsync()
        AutoUpdateManager(this).refreshIfDueAsync()
    }
}
