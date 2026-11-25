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

interface OrganizationNotifier {
    fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String)
    fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String)
    fun foregroundInfo(): ForegroundInfo
    fun monitoringNotification(): Notification
}

class DownloadNotificationManager(private val context: Context) : OrganizationNotifier {
    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Automatic organization",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Updates when supported Downloads are organized"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String) {
        val folderName = folderPath.substringAfterLast(" / ").substringAfterLast('/')
        Log.i(TAG, "Posting notification for successfully organized file: $fileName in $folderName")
        post(
            title = "File organized successfully",
            text = "$fileName organized into $folderName.",
            sourceKey = sourceKey
        )
    }

    override fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String) {
        Log.i(TAG, "Posting attention notification for file: $fileName, reason: $message")
        post(
            title = "File needs attention",
            text = "$fileName: ${message.take(160)}",
            sourceKey = sourceKey
        )
    }

    override fun foregroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Checking Downloads")
            .setContentText("Supported files are processed on this device.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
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
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("FileLens is monitoring Downloads")
            .setContentText("Supported files are organized on this device.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun post(title: String, text: String, sourceKey: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS permission not granted. Cannot post notification: $title")
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w(TAG, "Notifications are disabled for app. Cannot post notification: $title")
            return
        }

        try {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pendingIntent = PendingIntent.getActivity(
                context,
                sourceKey.hashCode(),
                intent,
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
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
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
        const val CHANNEL_ID = "automatic_organization"
        const val FOREGROUND_NOTIFICATION_ID = 7001
        const val MONITORING_NOTIFICATION_ID = 7002
        private const val TAG = "DownloadNotifications"
    }
}
