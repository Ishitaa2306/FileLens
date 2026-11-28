package com.example.intelligentfileorganizer.retention

import android.Manifest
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
import com.example.intelligentfileorganizer.MainActivity
import com.example.intelligentfileorganizer.R

class RetentionNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "retention_reminders"
        const val CHANNEL_NAME = "Retention Reminders"
        const val ACTION_KEEP = "com.example.intelligentfileorganizer.ACTION_RETENTION_KEEP"
        const val ACTION_DELETE = "com.example.intelligentfileorganizer.ACTION_RETENTION_DELETE"
        const val ACTION_REMIND_LATER = "com.example.intelligentfileorganizer.ACTION_RETENTION_REMIND_LATER"

        const val EXTRA_FILE_ID = "extra_file_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val TAG = "RetentionNotifier"
    }

    init {
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders when a document's retention period has expired"
                enableLights(true)
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    fun showRetentionExpiredNotification(fileId: Long, fileName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Cannot show retention notification: POST_NOTIFICATIONS permission not granted.")
            return
        }

        val notificationId = (fileId % Int.MAX_VALUE).toInt()

        // Content intent: open FileLens
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            fileId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action KEEP
        val keepIntent = Intent(context, RetentionNotificationReceiver::class.java).apply {
            action = ACTION_KEEP
            putExtra(EXTRA_FILE_ID, fileId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val keepPendingIntent = PendingIntent.getBroadcast(
            context,
            (fileId * 3 + 1).toInt(),
            keepIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action DELETE (Move to Recycle Bin)
        val deleteIntent = Intent(context, RetentionNotificationReceiver::class.java).apply {
            action = ACTION_DELETE
            putExtra(EXTRA_FILE_ID, fileId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val deletePendingIntent = PendingIntent.getBroadcast(
            context,
            (fileId * 3 + 2).toInt(),
            deleteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action REMIND ME LATER
        val remindIntent = Intent(context, RetentionNotificationReceiver::class.java).apply {
            action = ACTION_REMIND_LATER
            putExtra(EXTRA_FILE_ID, fileId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val remindPendingIntent = PendingIntent.getBroadcast(
            context,
            (fileId * 3 + 3).toInt(),
            remindIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("FileLens – Retention Reminder")
            .setContentText("Your retention period for $fileName has ended. Do you still need this document?")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Your retention period for $fileName has ended. Do you still need this document?"
            ))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "KEEP", keepPendingIntent)
            .addAction(0, "DELETE", deletePendingIntent)
            .addAction(0, "REMIND ME LATER", remindPendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    fun dismissNotification(notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }
}
