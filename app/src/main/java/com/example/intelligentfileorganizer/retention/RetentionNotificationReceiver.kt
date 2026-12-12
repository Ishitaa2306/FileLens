package com.example.intelligentfileorganizer.retention

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.domain.model.RetentionStatus

class RetentionNotificationReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "RetentionReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        val fileId = intent.getLongExtra(RetentionNotificationManager.EXTRA_FILE_ID, -1L)
        val notifId = intent.getIntExtra(RetentionNotificationManager.EXTRA_NOTIFICATION_ID, -1)

        Log.i(TAG, "Received action: $action for fileId: $fileId")

        if (notifId != -1) {
            RetentionNotificationManager(context).dismissNotification(notifId)
        }

        if (fileId == -1L) return

        // Dispatch background processing via WorkManager to avoid blocking or timeout in BroadcastReceiver
        val request = OneTimeWorkRequestBuilder<NotificationActionWorker>()
            .setInputData(
                workDataOf(
                    NotificationActionWorker.KEY_ACTION to action,
                    NotificationActionWorker.KEY_FILE_ID to fileId
                )
            )
            .build()

        WorkManager.getInstance(context).enqueue(request)
    }
}

class NotificationActionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_ACTION = "action"
        const val KEY_FILE_ID = "file_id"
        private const val TAG = "NotifActionWorker"
    }

    override suspend fun doWork(): Result {
        val action = inputData.getString(KEY_ACTION) ?: return Result.failure()
        val fileId = inputData.getLong(KEY_FILE_ID, -1L)
        if (fileId == -1L) return Result.failure()

        val app = applicationContext as? FileOrganizerApp ?: return Result.failure()
        val fileRepository = app.container.fileRepository
        val retentionScheduler = RetentionScheduler(applicationContext)

        when (action) {
            RetentionNotificationManager.ACTION_KEEP -> {
                Log.i(TAG, "Processing KEEP for file $fileId")
                fileRepository.markFileKept(fileId)
                retentionScheduler.cancelTimer(fileId)
            }
            RetentionNotificationManager.ACTION_DELETE -> {
                Log.i(TAG, "Processing DELETE (Recycle Bin) for file $fileId")
                retentionScheduler.cancelTimer(fileId)
                val result = fileRepository.moveToRecycleBin(fileId)
                if (result is com.example.intelligentfileorganizer.util.AppResult.Success) {
                    retentionScheduler.scheduleRecycleBinPurge(fileId)
                }
            }
            RetentionNotificationManager.ACTION_REMIND_LATER -> {
                Log.i(TAG, "Processing REMIND_LATER for file $fileId")
                fileRepository.recordRemindLater(fileId, delayHours = 24)
                retentionScheduler.scheduleReminder(fileId, delayHours = 24)
            }
        }

        return Result.success()
    }
}
