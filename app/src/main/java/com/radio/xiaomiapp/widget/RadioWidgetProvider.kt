package com.radio.xiaomiapp.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.ui.MainActivity

/**
 * 桌面小组件（4x1 与 2x2 两个 Provider，共用渲染逻辑）
 * 版本：0.3.0
 */
open class RadioWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_WIDGET_TOGGLE = "com.radio.xiaomiapp.widget.TOGGLE"
        const val ACTION_WIDGET_STOP = "com.radio.xiaomiapp.widget.STOP"
        const val ACTION_WIDGET_PLAY = "com.radio.xiaomiapp.widget.PLAY"
        const val ACTION_WIDGET_SCHEDULE = "com.radio.xiaomiapp.widget.SCHEDULE"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            listOf(
                RadioWidgetProvider::class.java,
                RadioWidgetSmallProvider::class.java
            ).forEach { clazz ->
                val component = ComponentName(context, clazz)
                manager.getAppWidgetIds(component).forEach { id ->
                    manager.updateAppWidget(id, buildViews(context, id))
                }
            }
        }

        fun buildViews(context: Context, widgetId: Int): RemoteViews {
            val snapshot = WidgetStateStore.read(context)
            val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 40)
            val compact = minWidth < 200 || minHeight > minWidth
            val layout = if (compact) R.layout.widget_radio_small else R.layout.widget_radio
            val views = RemoteViews(context.packageName, layout)

            views.setTextViewText(R.id.widget_name, snapshot.stationName.ifBlank { context.getString(R.string.app_name) })
            views.setTextViewText(
                R.id.widget_status,
                buildString {
                    append(WidgetStateStore.statusText(snapshot.status))
                    if (snapshot.deviceName.isNotBlank()) append(" · ").append(snapshot.deviceName)
                }
            )
            val playing = snapshot.status == "PLAYING" || snapshot.status == "BUFFERING"
            views.setImageViewResource(
                R.id.widget_toggle,
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            val openIntent = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_PLAYER),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)

            views.setOnClickPendingIntent(
                R.id.widget_toggle,
                PendingIntent.getBroadcast(
                    context, 11,
                    Intent(context, RadioWidgetProvider::class.java).apply { action = ACTION_WIDGET_TOGGLE },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.widget_stop,
                PendingIntent.getBroadcast(
                    context, 12,
                    Intent(context, RadioWidgetProvider::class.java).apply { action = ACTION_WIDGET_STOP },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.widget_schedule,
                PendingIntent.getBroadcast(
                    context, 13,
                    Intent(context, RadioWidgetProvider::class.java).apply { action = ACTION_WIDGET_SCHEDULE },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            return views
        }

        fun handleAction(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_WIDGET_TOGGLE -> {
                    val snapshot = WidgetStateStore.read(context)
                    val idle = snapshot.status == "IDLE" || snapshot.status == "ERROR"
                    if (idle && snapshot.stationId > 0) {
                        // 空闲时“播放/暂停”= 续播上次电台（含多输出设备）
                        val outputs = com.radio.xiaomiapp.core.model.OutputTarget.decode(snapshot.outputsSpec)
                        if (outputs.isNotEmpty()) {
                            PlaybackService.play(context, snapshot.stationId, outputs, snapshot.volume)
                        } else {
                            PlaybackService.play(
                                context,
                                snapshot.stationId,
                                snapshot.deviceId.takeIf { it > 0 },
                                snapshot.volume
                            )
                        }
                    } else {
                        PlaybackService.toggle(context)
                    }
                }
                ACTION_WIDGET_STOP -> PlaybackService.stop(context)
                ACTION_WIDGET_PLAY -> {
                    val snapshot = WidgetStateStore.read(context)
                    if (snapshot.stationId > 0) {
                        val outputs = com.radio.xiaomiapp.core.model.OutputTarget.decode(snapshot.outputsSpec)
                        if (outputs.isNotEmpty()) {
                            PlaybackService.play(context, snapshot.stationId, outputs, snapshot.volume)
                        } else {
                            PlaybackService.play(
                                context,
                                snapshot.stationId,
                                snapshot.deviceId.takeIf { it > 0 },
                                snapshot.volume
                            )
                        }
                    } else {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_PLAYER)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                ACTION_WIDGET_SCHEDULE -> {
                    // RemoteViews 无法直接编辑表单：打开 App 定时页并自动弹出新建窗口，
                    // 当前播放的电台/设备会自动预填
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_SCHEDULE)
                            .putExtra(MainActivity.EXTRA_NEW_SCHEDULE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                }
            }
            updateAll(context)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context, id))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_TOGGLE, ACTION_WIDGET_STOP, ACTION_WIDGET_PLAY,
            ACTION_WIDGET_SCHEDULE -> handleAction(context, intent)
        }
    }
}
