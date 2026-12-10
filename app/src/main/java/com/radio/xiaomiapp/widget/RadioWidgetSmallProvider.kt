package com.radio.xiaomiapp.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/**
 * 2x2 小组件
 * 版本：0.1.0
 */
class RadioWidgetSmallProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, RadioWidgetProvider.buildViews(context, id))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            RadioWidgetProvider.ACTION_WIDGET_TOGGLE,
            RadioWidgetProvider.ACTION_WIDGET_STOP,
            RadioWidgetProvider.ACTION_WIDGET_PLAY -> RadioWidgetProvider.handleAction(context, intent)
        }
    }
}
