package com.example.intelligentfileorganizer.data.repository

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.MainActivity
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager

enum class DuplicateResolutionAction {
    STILL_DOWNLOAD,
    OPEN_EXISTING,
    CANCEL
}

class DuplicateNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val duplicateId = intent.getStringExtra(EXTRA_DUPLICATE_ID) ?: return
        val existingFileId = intent.getLongExtra(EXTRA_EXISTING_FILE_ID, -1L)
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (notifId != -1) {
            DownloadNotificationManager(context).dismissNotification(notifId)
        }

        if (action == ACTION_OPEN_EXISTING && existingFileId > 0L) {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(DownloadNotificationManager.EXTRA_OPEN_FILE_ID, existingFileId)
            }
            context.startActivity(openAppIntent)
        }

        val resolution = when (action) {
            ACTION_OPEN_EXISTING -> DuplicateResolutionAction.OPEN_EXISTING.name
            ACTION_STILL_DOWNLOAD -> DuplicateResolutionAction.STILL_DOWNLOAD.name
            ACTION_CANCEL_DUPLICATE -> DuplicateResolutionAction.CANCEL.name
            else -> return
        }

        val request = OneTimeWorkRequestBuilder<DuplicateActionWorker>()
            .setInputData(
                workDataOf(
                    DuplicateActionWorker.KEY_DUPLICATE_ID to duplicateId,
                    DuplicateActionWorker.KEY_ACTION to resolution
                )
            )
            .build()
        WorkManager.getInstance(context).enqueue(request)
    }

    companion object {
        const val ACTION_OPEN_EXISTING = "com.example.intelligentfileorganizer.ACTION_DUPLICATE_OPEN_EXISTING"
        const val ACTION_STILL_DOWNLOAD = "com.example.intelligentfileorganizer.ACTION_DUPLICATE_STILL_DOWNLOAD"
        const val ACTION_CANCEL_DUPLICATE = "com.example.intelligentfileorganizer.ACTION_DUPLICATE_CANCEL"
        const val EXTRA_DUPLICATE_ID = "extra_duplicate_id"
        const val EXTRA_EXISTING_FILE_ID = "extra_existing_file_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}

class DuplicateActionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val duplicateId = inputData.getString(KEY_DUPLICATE_ID) ?: return Result.failure()
        val actionName = inputData.getString(KEY_ACTION) ?: return Result.failure()
        val action = runCatching { DuplicateResolutionAction.valueOf(actionName) }.getOrNull()
            ?: return Result.failure()

        val app = applicationContext as? FileOrganizerApp ?: return Result.failure()
        app.container.automaticOrganizationRepository.resolvePendingDuplicate(duplicateId, action)
        return Result.success()
    }

    companion object {
        const val KEY_DUPLICATE_ID = "duplicate_id"
        const val KEY_ACTION = "resolution_action"
    }
}
