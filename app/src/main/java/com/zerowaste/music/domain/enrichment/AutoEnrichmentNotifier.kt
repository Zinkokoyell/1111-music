package com.zerowaste.music.domain.enrichment

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zerowaste.music.MainActivity

class AutoEnrichmentNotifier(context: Context) {
    private val appContext = context.applicationContext

    fun notifySynced(
        count: Int,
        enrichedWithAi: Boolean,
        sampleTitles: List<String> = emptyList()
    ) {
        if (count <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel()

        val summaryText = if (enrichedWithAi) {
            "$count new song(s) added & AI-tagged"
        } else {
            "$count new song(s) added to library"
        }
        val titlePreview = sampleTitles
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(3)
            .joinToString(", ")

        val contentText = if (enrichedWithAi && titlePreview.isNotEmpty()) {
            "$summaryText · $titlePreview"
        } else {
            summaryText
        }

        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(NOTIFICATION_TITLE)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (titlePreview.isNotEmpty()) {
            builder.setStyle(
                NotificationCompat.BigTextStyle().bigText("$summaryText\n$titlePreview")
            )
        }

        try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between check and notify
        }
    }

    private fun ensureChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "music_sync_channel"
        const val CHANNEL_NAME = "Library Updates"
        private const val NOTIFICATION_TITLE = "ZeroWaste Music"
        private const val NOTIFICATION_ID = 2001
    }
}
