package com.muzrc.downloadmy.service

import android.Manifest
import android.app.Notification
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
import com.muzrc.downloadmy.MainActivity
import com.muzrc.downloadmy.R
import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.receiver.DownloadActionReceiver
import com.muzrc.downloadmy.util.FormatUtils

class DownloadNotificationHelper(private val context: Context) {

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        val activeChannel = NotificationChannel(
            AppConstants.CHANNEL_DOWNLOAD_ID,
            context.getString(R.string.notif_channel_download_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_download_desc)
            setShowBadge(false)
        }

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS_ID,
            "Status & Pengesahan Muat Turun",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Makluman selesai, ralat, atau amaran fail corrupt"
        }

        manager.createNotificationChannel(activeChannel)
        manager.createNotificationChannel(statusChannel)
    }

    fun buildActiveNotification(
        downloadId: Long,
        fileName: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long,
        isVerifying: Boolean = false,
        verifyPercent: Int = 0
    ): Notification {
        val openIntent = createOpenAppIntent()
        val pauseIntent = createActionIntent(AppConstants.ACTION_PAUSE_DOWNLOAD, downloadId, 100)
        val cancelIntent = createActionIntent(AppConstants.ACTION_CANCEL_DOWNLOAD, downloadId, 200)

        val percent = when {
            isVerifying -> verifyPercent.coerceIn(0, 100)
            totalBytes > 0L -> ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
            else -> 0
        }
        val indeterminate = !isVerifying && totalBytes <= 0L

        val contentText = if (isVerifying) {
            "Mengesahkan integriti SHA-256... $percent%"
        } else if (totalBytes > 0L) {
            val sizePart = "${FormatUtils.formatBytes(downloadedBytes)} / ${FormatUtils.formatBytes(totalBytes)}"
            val speedPart = FormatUtils.formatSpeed(speedBytesPerSec)
            val etaPart = FormatUtils.formatEta(etaSeconds)
            "$sizePart • $speedPart • Baki $etaPart"
        } else {
            "${FormatUtils.formatBytes(downloadedBytes)} dimuat turun • ${FormatUtils.formatSpeed(speedBytesPerSec)}"
        }

        return NotificationCompat.Builder(context, AppConstants.CHANNEL_DOWNLOAD_ID)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle(fileName)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, indeterminate)
            .addAction(0, "Jeda", pauseIntent)
            .addAction(0, "Batal", cancelIntent)
            .build()
    }

    fun buildPreparingNotification(title: String = "DownloadMY", subtitle: String = "Menyediakan muat turun..."): Notification {
        return NotificationCompat.Builder(context, AppConstants.CHANNEL_DOWNLOAD_ID)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(createOpenAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, 0, true)
            .build()
    }

    fun notifyStatus(
        downloadId: Long,
        title: String,
        message: String,
        showResumeAction: Boolean = false
    ) {
        if (!canPostNotifications()) return

        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS_ID)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(createOpenAppIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (showResumeAction) {
            val resumeIntent = createActionIntent(AppConstants.ACTION_RESUME_DOWNLOAD, downloadId, 300)
            builder.addAction(0, "Sambung", resumeIntent)
        }

        val notifId = STATUS_NOTIF_BASE_ID + (downloadId % 1000L).toInt()
        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun updateForegroundNotification(notification: Notification) {
        if (!canPostNotifications()) return
        runCatching {
            NotificationManagerCompat.from(context).notify(AppConstants.NOTIF_DOWNLOAD_ID, notification)
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun createOpenAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createActionIntent(action: String, downloadId: Long, requestOffset: Int): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java).apply {
            this.action = action
            putExtra(AppConstants.EXTRA_DOWNLOAD_ID, downloadId)
        }
        val reqCode = requestOffset + (downloadId % 100L).toInt()
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val CHANNEL_STATUS_ID = "downloadmy_status_channel"
        private const val STATUS_NOTIF_BASE_ID = 2000
    }
}
