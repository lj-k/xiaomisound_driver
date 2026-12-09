package com.radio.xiaomiapp.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.radio.xiaomiapp.R

/**
 * 前台播放服务
 * version: 0.0.1
 * 
 * 在后台播放网络音频时保持应用存活
 */
class PlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "radio_playback_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "action_start"
        const val ACTION_PAUSE = "action_pause"
        const val ACTION_STOP = "action_stop"
        const val ACTION_RESUME = "action_resume"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_MODE = "extra_mode"

        fun startService(context: Context, url: String, mode: String = RadioPlayer.MODE_LOCAL) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_MODE, mode)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private lateinit var player: RadioPlayer

    override fun onCreate() {
        super.onCreate()
        player = RadioPlayer(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val mode = intent.getStringExtra(EXTRA_MODE) ?: RadioPlayer.MODE_LOCAL
                player.play(url, mode)
                startForeground(NOTIFICATION_ID, buildNotification("正在播放...", url))
            }
            ACTION_PAUSE -> {
                player.pause()
                updateNotification("已暂停", player.currentUrl ?: "")
            }
            ACTION_RESUME -> {
                player.resume()
                updateNotification("正在播放...", player.currentUrl ?: "")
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
        player.stop()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "收音机播放",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "网络收音机正在播放"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val notificationBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content.take(50))
            .setSmallIcon(R.drawable.ic_radio)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        // 控制按钮
        val pauseIntent = Intent(this, PlaybackService::class.java).apply {
            action = ACTION_PAUSE
        }
        val stopIntent = Intent(this, PlaybackService::class.java).apply {
            action = ACTION_STOP
        }

        val pausePendingIntent = PendingIntent.getService(
            this, 0, pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        notificationBuilder.addAction(0, "暂停", pausePendingIntent)
        notificationBuilder.addAction(0, "停止", stopPendingIntent)

        return notificationBuilder.build()
    }

    private fun updateNotification(title: String, content: String) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.notify(NOTIFICATION_ID, buildNotification(title, content))
    }
}
