package com.example.intelligentfileorganizer.storage

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.example.intelligentfileorganizer.MainActivity
import com.example.intelligentfileorganizer.R
import com.example.intelligentfileorganizer.data.repository.DuplicateNotificationReceiver

interface OrganizationNotifier {
    fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String)
    fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String)
    fun notifyDuplicateDownload(
        duplicateId: String,
        fileName: String,
        existingFolderPath: String,
        existingFileId: Long
    ) {}
    fun dismissNotification(notificationId: Int) {}
    fun foregroundInfo(): ForegroundInfo
    fun monitoringNotification(): Notification
}

class DownloadNotificationManager(private val context: Context) : OrganizationNotifier {
    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            val alertChannel = NotificationChannel(
                CHANNEL_ID,
                "Organization & Duplicate Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when files are moved for review or duplicate downloads are detected"
            }
            val monitoringChannel = NotificationChannel(
                MONITORING_CHANNEL_ID,
                "Background Monitoring Status",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Silent ongoing status while FileLens watches Downloads"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(alertChannel)
            nm.createNotificationChannel(monitoringChannel)
        }
    }

    override fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String) {
        val folderName = folderPath.substringAfterLast(" / ").substringAfterLast('/')
        Log.i(TAG, "Posting notification for moved file: $fileName -> $folderName (user review pending)")
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_HISTORY, true)
        }
        post(
            title = "File moved — User review pending",
            text = "$fileName has moved to $folderName. User review pending.",
            sourceKey = sourceKey,
            tapIntent = tapIntent
        )
    }

    override fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String) {
        Log.i(TAG, "Posting attention notification for file: $fileName, reason: $message")
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        post(
            title = "File needs attention",
            text = "$fileName: ${message.take(160)}",
            sourceKey = sourceKey,
            tapIntent = tapIntent
        )
    }

    override fun notifyDuplicateDownload(
        duplicateId: String,
        fileName: String,
        existingFolderPath: String,
        existingFileId: Long
    ) {
        if (!canPostNotifications()) return
        val folderName = existingFolderPath.substringAfterLast(" / ").substringAfterLast('/')
            .ifBlank { "FileLens" }
        val notifId = duplicateNotificationId(duplicateId)

        try {
            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_DUPLICATE_ID, duplicateId)
            }
            val contentPendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val openIntent = Intent(context, DuplicateNotificationReceiver::class.java).apply {
                action = DuplicateNotificationReceiver.ACTION_OPEN_EXISTING
                putExtra(DuplicateNotificationReceiver.EXTRA_DUPLICATE_ID, duplicateId)
                putExtra(DuplicateNotificationReceiver.EXTRA_EXISTING_FILE_ID, existingFileId)
                putExtra(DuplicateNotificationReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val openPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 3 + 1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val keepIntent = Intent(context, DuplicateNotificationReceiver::class.java).apply {
                action = DuplicateNotificationReceiver.ACTION_STILL_DOWNLOAD
                putExtra(DuplicateNotificationReceiver.EXTRA_DUPLICATE_ID, duplicateId)
                putExtra(DuplicateNotificationReceiver.EXTRA_EXISTING_FILE_ID, existingFileId)
                putExtra(DuplicateNotificationReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val keepPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 3 + 2,
                keepIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cancelIntent = Intent(context, DuplicateNotificationReceiver::class.java).apply {
                action = DuplicateNotificationReceiver.ACTION_CANCEL_DUPLICATE
                putExtra(DuplicateNotificationReceiver.EXTRA_DUPLICATE_ID, duplicateId)
                putExtra(DuplicateNotificationReceiver.EXTRA_EXISTING_FILE_ID, existingFileId)
                putExtra(DuplicateNotificationReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val cancelPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 3 + 3,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val body = "$fileName is already saved in $folderName. Choose whether to open existing, still download, or cancel."
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("File already downloaded")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(contentPendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addAction(0, "Open Existing", openPendingIntent)
                .addAction(0, "Still Download", keepPendingIntent)
                .addAction(0, "Cancel", cancelPendingIntent)
                .build()

            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to post duplicate notification for $fileName", error)
        }
    }

    override fun dismissNotification(notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    override fun foregroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, MONITORING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Checking Downloads")
            .setContentText("Supported files are processed on this device.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                FOREGROUND_NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    override fun monitoringNotification(): Notification =
        NotificationCompat.Builder(context, MONITORING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("FileLens is monitoring Downloads")
            .setContentText("Supported files are moved and organized on this device.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS permission not granted.")
            return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w(TAG, "Notifications are disabled for app.")
            return false
        }
        return true
    }

    private fun post(title: String, text: String, sourceKey: String, tapIntent: Intent) {
        if (!canPostNotifications()) return
        try {
            val pendingIntent = PendingIntent.getActivity(
                context,
                sourceKey.hashCode(),
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(context).notify(sourceKey.hashCode(), notification)
            Log.d(TAG, "Notification posted successfully for sourceKey=$sourceKey, title=$title")
        } catch (error: SecurityException) {
            Log.w(TAG, "Notification permission is unavailable; activity history remains in the app.", error)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to post notification for $title", error)
        }
    }

    companion object {
        const val CHANNEL_ID = "automatic_organization_alerts"
        const val MONITORING_CHANNEL_ID = "background_monitoring_status"
        const val FOREGROUND_NOTIFICATION_ID = 7001
        const val MONITORING_NOTIFICATION_ID = 7002
        const val EXTRA_OPEN_HISTORY = "extra_open_history"
        const val EXTRA_OPEN_FILE_ID = "extra_open_file_id"
        const val EXTRA_DUPLICATE_ID = "extra_duplicate_id"
        private const val DUPLICATE_NOTIFICATION_OFFSET = 80_000
        private const val TAG = "DownloadNotifications"

        fun duplicateNotificationId(duplicateId: String): Int =
            DUPLICATE_NOTIFICATION_OFFSET + (duplicateId.hashCode() and 0x0FFF)
    }
}
