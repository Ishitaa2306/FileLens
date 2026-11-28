package com.example.intelligentfileorganizer.retention

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.domain.model.RetentionStatus

class RetentionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_FILE_ID = "file_id"
        private const val TAG = "RetentionWorker"
    }

    override suspend fun doWork(): Result {
        val fileId = inputData.getLong(KEY_FILE_ID, -1L)
        if (fileId == -1L) {
            Log.e(TAG, "RetentionWorker started with invalid file ID.")
            return Result.failure()
        }

        val app = applicationContext as? FileOrganizerApp ?: return Result.failure()
        val fileDao = app.container.database.fileDao()
        val fileEntity = fileDao.getFileById(fileId) ?: run {
            Log.d(TAG, "File $fileId no longer exists; skipping retention alert.")
            return Result.success()
        }

        // If file is in Recycle Bin or Forever / already Kept, do nothing
        if (fileEntity.isInRecycleBin || fileEntity.retentionStatus == RetentionStatus.KEPT.name) {
            Log.d(TAG, "File $fileId is either in recycle bin or marked kept.")
            return Result.success()
        }

        val now = System.currentTimeMillis()
        val expiry = fileEntity.expiryTimestamp

        // Check if expiry has actually arrived (WorkManager may wake up slightly early or on reconciliation)
        if (expiry != null && now >= expiry) {
            Log.i(TAG, "Retention period ended for file $fileId (${fileEntity.storedName}). Updating status and alerting.")
            val updated = fileEntity.copy(
                retentionStatus = RetentionStatus.EXPIRED.name,
                updatedAt = now
            )
            fileDao.updateFile(updated)

            val notifier = RetentionNotificationManager(applicationContext)
            notifier.showRetentionExpiredNotification(fileId, fileEntity.storedName)
        } else if (expiry != null && now < expiry) {
            // Re-schedule for remaining time
            val remaining = expiry - now
            Log.d(TAG, "File $fileId not yet expired. Re-scheduling for $remaining ms.")
            RetentionScheduler(applicationContext).scheduleTimer(fileId, remaining)
        }

        return Result.success()
    }
}
