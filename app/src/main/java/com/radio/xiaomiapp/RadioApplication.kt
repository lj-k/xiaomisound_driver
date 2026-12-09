package com.radio.xiaomiapp

import android.app.Application
import com.radio.xiaomiapp.data.AppDatabase
import com.radio.xiaomiapp.data.repository.RadioSourceRepository
import com.radio.xiaomiapp.data.repository.ScheduleTaskRepository
import com.radio.xiaomiapp.data.repository.SpeakerDeviceRepository

/**
 * 应用入口类
 * version: 0.0.1
 */
class RadioApplication : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var radioSourceRepository: RadioSourceRepository
        private set

    lateinit var speakerDeviceRepository: SpeakerDeviceRepository
        private set

    lateinit var scheduleTaskRepository: ScheduleTaskRepository
        private set

    override fun onCreate() {
        super.onCreate()

        // 初始化数据库
        database = AppDatabase.getDatabase(this)

        // 初始化Repository
        radioSourceRepository = RadioSourceRepository(database.radioSourceDao())
        speakerDeviceRepository = SpeakerDeviceRepository(database.speakerDeviceDao())
        scheduleTaskRepository = ScheduleTaskRepository(database.scheduleTaskDao())
    }
}
