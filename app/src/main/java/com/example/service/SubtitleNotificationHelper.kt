package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object SubtitleNotificationHelper {
    const val CHANNEL_ID = "parsa_sub_gen_progress"
    const val RESULT_CHANNEL_ID = "parsa_sub_gen_result"
    const val FOREGROUND_NOTIF_ID = 5091
    const val BACKGROUND_PROGRESS_NOTIF_ID = 5092

    fun ensureChannels(notificationManager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progressChannel = NotificationChannel(
                CHANNEL_ID,
                "Subtitle Generation Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val resultChannel = NotificationChannel(
                RESULT_CHANNEL_ID,
                "Subtitle Generation Status",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            notificationManager.createNotificationChannel(progressChannel)
            notificationManager.createNotificationChannel(resultChannel)
        }
    }

    fun buildProgressNotification(
        context: Context,
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
        jobId: String?,
        pauseActionLabel: String = "Pause"
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            200,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pip_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .setContentIntent(openIntent)

        if (!jobId.isNullOrBlank()) {
            val pauseBroadcast = Intent(context, BootAndUpdateReceiver::class.java).apply {
                action = BootAndUpdateReceiver.ACTION_PAUSE_JOB
                putExtra(SubtitleGenerationService.EXTRA_JOB_ID, jobId)
            }
            val pausePending = PendingIntent.getBroadcast(
                context,
                jobId.hashCode(),
                pauseBroadcast,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(R.drawable.ic_pip_pause, pauseActionLabel, pausePending)
        }
        return builder.build()
    }

    fun postResultNotification(
        context: Context,
        notificationManager: NotificationManager,
        jobId: String,
        title: String,
        text: String,
        isError: Boolean,
        retryActionLabel: String = "Retry"
    ) {
        val openIntent = PendingIntent.getActivity(
            context,
            300 + jobId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pip_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (isError) {
            val retryServiceIntent = Intent(context, SubtitleGenerationService::class.java).apply {
                action = SubtitleGenerationService.ACTION_START_OR_RESUME
                putExtra(SubtitleGenerationService.EXTRA_JOB_ID, jobId)
            }
            val retryPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    context,
                    400 + jobId.hashCode(),
                    retryServiceIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    context,
                    400 + jobId.hashCode(),
                    retryServiceIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            builder.addAction(R.drawable.ic_pip_play, retryActionLabel, retryPending)
        }

        notificationManager.notify(resultNotifId(jobId), builder.build())
    }

    fun cancelResultNotification(notificationManager: NotificationManager, jobId: String) {
        notificationManager.cancel(resultNotifId(jobId))
    }

    fun resultNotifId(jobId: String): Int = 6000 + (jobId.hashCode() and 0x0FFF)
}
