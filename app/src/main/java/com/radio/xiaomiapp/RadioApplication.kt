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
 *
 * HyperOS 3 / Android 16 上设备启动后 BootReceiver → ScheduleReceiver → PlaybackService
 * 这一链路可能在 Application.onCreate() 完成之前被触发（比如开机广播进程冷启动），
 * 因此必须在 super.onCreate() 之前就设置 instance，避免 NPE/IllegalStateException 闪退。
 */
class RadioApplication : Application() {

    // 全部用 lazy —— 构造函数不初始化，只有 getInstance() 被调用时才真正初始化，
    // 解决部分 ROM 冷启动时 Application 实例创建但 onCreate 还没跑完就被访问的闪退。
    val database by lazy { AppDatabase.getInstance(this) }
    val radioSourceRepository by lazy { RadioSourceRepository(database.radioSourceDao()) }
    val speakerDeviceRepository by lazy { SpeakerDeviceRepository(database.speakerDeviceDao()) }
    val scheduleTaskRepository by lazy { ScheduleTaskRepository(database.scheduleTaskDao()) }
    val scheduleScheduler by lazy { ScheduleScheduler(this) }

    override fun onCreate() {
        // 关键：在 super.onCreate() 之前就把 instance 设好，
        // 确保任何地方（包括 BroadcastReceiver/Service 冷启动路径）访问 getInstance() 都能拿到。
        instance = this
        super.onCreate()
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
                enableLights(false); enableVibration(false); setShowBadge(false)
            }

            val schedule = NotificationChannel(
                CHANNEL_SCHEDULE,
                getString(R.string.channel_schedule_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_schedule_desc)
                enableLights(true); enableVibration(true)
            }

            manager.createNotificationChannels(listOf(playback, schedule))
        }
    }

    companion object {
        const val CHANNEL_PLAYBACK = "radio_playback"
        const val CHANNEL_SCHEDULE = "radio_schedule"

        @Volatile
        private var instance: RadioApplication? = null

        /** 安全获取 Application 单例。
         *  HyperOS 3 冷启动路径（Boot → Receiver → Service）可能在 onCreate 之前被调用，
         *  此时系统已经创建了 Application 实例但我们的 lazy 初始化还没跑。
         *  用 context 参数兜底直接 cast，避免 IllegalStateException 闪退。 */
        fun getInstance(context: Context? = null): RadioApplication {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                val app = context?.applicationContext as? RadioApplication
                    ?: context as? RadioApplication
                if (app != null) { instance = app; return app }
                // 最后兜底：从系统 Application 取
                val systemApp = context?.packageManager?.let {
                    @Suppress("DEPRECATION")
                    Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication")
                        .invoke(null) as? Application
                }
                if (systemApp != null) {
                    val casted = systemApp as? RadioApplication
                        ?: throw IllegalStateException("Application instance is not RadioApplication: ${systemApp::class.java.name}")
                    instance = casted
                    return casted
                }
                throw IllegalStateException("RadioApplication not yet created")
            }
        }
    }
}
