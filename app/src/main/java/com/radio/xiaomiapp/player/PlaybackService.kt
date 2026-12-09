package com.radio.xiaomiapp.player

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import com.radio.xiaomiapp.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 前台播放服务 —— 持有单一 [RadioPlayer] 实例。
 *
 * 通过 startService / startForegroundService 启动，Intent 中携带：
 * - ACTION_START + EXTRA_URL
 * - ACTION_PAUSE / ACTION_RESUME / ACTION_STOP
 * - EXTRA_MODE：local / speaker
 * - EXTRA_SPEAKER_ID：当 speaker 模式时，从仓库查出设备
 */
class PlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var player: RadioPlayer

    override fun onCreate() {
        super.onCreate()
        player = RadioPlayer(this.applicationContext)
        startForeground(NOTIF_ID, buildNotification("未在播放"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent ?: return START_NOT_STICKY

        when (intent.action) {
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_LOCAL

                if (mode == MODE_SPEAKER) {
                    val speakerId = intent.getLongExtra(EXTRA_SPEAKER_ID, -1)
                    if (speakerId > 0) {
                        scope.launch(Dispatchers.IO) {
                            val app = RadioApplication.getInstance(this@PlaybackService)
                            val device = app.speakerDeviceRepository.getById(speakerId)
                            if (device != null) {
                                player.switchToSpeaker(device)
                                player.play(url)
                            }
                        }
                    }
                } else {
                    player.switchToLocal()
                    player.play(url)
                }
                updateNotification("正在播放")
            }

            ACTION_PAUSE -> {
                player.pause()
                updateNotification("已暂停")
            }

            ACTION_RESUME -> {
                player.resume()
                updateNotification("正在播放")
            }

            ACTION_STOP -> {
                player.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    // ========================== 通知 ==========================

    private fun updateNotification(text: String) {
        startForeground(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, RadioApplication.CHANNEL_PLAYBACK)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    // ========================== 静态工厂 ==========================

    companion object {
        private const val NOTIF_ID = 1001

        const val ACTION_START = "com.radio.xiaomiapp.action.PLAYBACK_START"
        const val ACTION_PAUSE = "com.radio.xiaomiapp.action.PLAYBACK_PAUSE"
        const val ACTION_RESUME = "com.radio.xiaomiapp.action.PLAYBACK_RESUME"
        const val ACTION_STOP = "com.radio.xiaomiapp.action.PLAYBACK_STOP"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_SPEAKER_ID = "extra_speaker_id"

        const val MODE_LOCAL = "local"
        const val MODE_SPEAKER = "speaker"

        /** 启动 PlaybackService 开始播放。 */
        fun start(context: Context, url: String, speaker: SpeakerDevice?) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_MODE, if (speaker != null) MODE_SPEAKER else MODE_LOCAL)
                if (speaker != null) putExtra(EXTRA_SPEAKER_ID, speaker.id)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun pause(context: Context) {
            context.startService(Intent(context, PlaybackService::class.java).apply {
                action = ACTION_PAUSE
            })
        }

        fun resume(context: Context) {
            context.startService(Intent(context, PlaybackService::class.java).apply {
                action = ACTION_RESUME
            })
        }

        fun stop(context: Context) {
            context.startService(Intent(context, PlaybackService::class.java).apply {
                action = ACTION_STOP
            })
        }
    }
}
