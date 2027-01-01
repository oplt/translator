package com.livecaption.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.livecaption.app.MainActivity
import com.livecaption.app.R
import com.livecaption.app.domain.glasses.GlassesInputSource

/**
 * Foreground-service notification channel and persistent notification.
 * Actions: PAUSE, RESUME, STOP — all via explicit PendingIntents with FLAG_IMMUTABLE.
 */
class NotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "livecaption_foreground"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.livecaption.app.action.START"
        const val ACTION_PAUSE = "com.livecaption.app.action.PAUSE"
        const val ACTION_RESUME = "com.livecaption.app.action.RESUME"
        const val ACTION_STOP = "com.livecaption.app.action.STOP"

        fun inputSourceLabel(source: GlassesInputSource): String =
            if (source == GlassesInputSource.GLASSES) "Smart glasses" else "Phone"
    }

    fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Caption",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Microphone capture and live translation"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildNotification(
        isPaused: Boolean,
        inputSource: GlassesInputSource = GlassesInputSource.PHONE,
        processingDelayed: Boolean = false
    ): Notification {
        val contentIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = PendingIntent.getService(
            context, 1,
            Intent(context, CaptionService::class.java).apply { action = ACTION_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val resumeIntent = PendingIntent.getService(
            context, 2,
            Intent(context, CaptionService::class.java).apply { action = ACTION_RESUME },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            context, 3,
            Intent(context, CaptionService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Live Caption")
            .setContentText(
                (if (isPaused) "Paused" else if (processingDelayed) "Processing delayed" else "Listening…") +
                    " · " + inputSourceLabel(inputSource)
            )
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)

        if (isPaused) {
            builder.addAction(0, "Resume", resumeIntent)
        } else {
            builder.addAction(0, "Pause", pauseIntent)
        }
        builder.addAction(0, "Stop", stopIntent)

        return builder.build()
    }
}
