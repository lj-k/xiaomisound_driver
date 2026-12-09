package com.radio.xiaomiapp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.radio.xiaomiapp.data.AppDatabase
import com.radio.xiaomiapp.data.repository.RadioSourceRepository
import com.radio.xiaomiapp.data.repository.ScheduleTaskRepository
import com.radio.xiaomiapp.data.repository.SpeakerDeviceRepository
import com.radio.xiaomiapp.scheduler.ScheduleScheduler

/**
 * 应用级 Application —— 持有单例数据库、Repository 以及调度器。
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
    lateinit var scheduleScheduler: ScheduleScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        database = AppDatabase.getInstance(this)
        radioSourceRepository = RadioSourceRepository(database.radioSourceDao())
        speakerDeviceRepository = SpeakerDeviceRepository(database.speakerDeviceDao())
        scheduleTaskRepository = ScheduleTaskRepository(database.scheduleTaskDao())
        scheduleScheduler = ScheduleScheduler(this)

        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val playback = NotificationChannel(
                CHANNEL_PLAYBACK,
                getString(R.string.channel_playback_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_playback_desc)
                enableLights(false)
                enableVibration(false)
                setShowBadge(false)
            }

            val schedule = NotificationChannel(
                CHANNEL_SCHEDULE,
                getString(R.string.channel_schedule_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_schedule_desc)
                enableLights(true)
                enableVibration(true)
            }

            manager.createNotificationChannels(listOf(playback, schedule))
        }
    }

    companion object {
        const val CHANNEL_PLAYBACK = "radio_playback"
        const val CHANNEL_SCHEDULE = "radio_schedule"

        @Volatile
        private var instance: RadioApplication? = null

        fun getInstance(): RadioApplication =
            instance ?: throw IllegalStateException("RadioApplication not yet created")
    }
}
