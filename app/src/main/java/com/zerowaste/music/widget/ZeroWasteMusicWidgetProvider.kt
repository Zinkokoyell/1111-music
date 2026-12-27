package com.zerowaste.music.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.zerowaste.music.MainActivity
import com.zerowaste.music.player.PlaybackService

class ZeroWasteMusicWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetUpdater.refreshCurrent(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != WidgetUpdater.ACTION_PLAY_PAUSE &&
            action != WidgetUpdater.ACTION_PREV &&
            action != WidgetUpdater.ACTION_NEXT
        ) {
            return
        }

        val service = PlaybackService.activeInstance
        if (service != null) {
            service.handleWidgetAction(action)
        } else {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.startActivity(openIntent)
        }
    }
}