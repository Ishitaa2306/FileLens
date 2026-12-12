package com.example.intelligentfileorganizer.retention

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.intelligentfileorganizer.FileOrganizerApp

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED ||
            intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            Log.i("BootCompletedReceiver", "Device reboot or package update detected. Reconciling retention timers.")
            val request = OneTimeWorkRequestBuilder<RetentionReconciliationWorker>().build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}

class RetentionReconciliationWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FileOrganizerApp ?: return Result.failure()
        val fileDao = app.container.database.fileDao()
        val scheduler = RetentionScheduler(applicationContext)
        val notifier = RetentionNotificationManager(applicationContext)

        val now = System.currentTimeMillis()

        // 1. Files that expired while device was off
        val expiredFiles = fileDao.getExpiredFiles(now)
        for (file in expiredFiles) {
            val updated = file.copy(
                retentionStatus = "EXPIRED",
                updatedAt = now
            )
            fileDao.updateFile(updated)
            notifier.showRetentionExpiredNotification(file.id, file.storedName)
        }

        // 2. Active timed files that need future scheduling
        val activeFiles = fileDao.getActiveTimedFiles(now)
        for (file in activeFiles) {
            val remaining = (file.expiryTimestamp ?: now) - now
            if (remaining > 0) {
                scheduler.scheduleTimer(file.id, remaining)
            }
        }

        // 3. Purge expired Recycle Bin items (older than 30 days) and reschedule remaining ones
        val fileRepository = app.container.fileRepository
        fileRepository.purgeExpiredRecycleBinFiles(now)
        val remainingRecycled = fileDao.getRecycleBinFiles()
        val thirtyDaysMs = java.util.concurrent.TimeUnit.DAYS.toMillis(
            com.example.intelligentfileorganizer.data.repository.FileRepository.RECYCLE_BIN_RETENTION_DAYS
        )
        for (recycled in remainingRecycled) {
            val purgeAt = recycled.expiryTimestamp
                ?: recycled.recycledAt?.plus(thirtyDaysMs)
                ?: continue
            val remaining = (purgeAt - now).coerceAtLeast(0L)
            scheduler.scheduleRecycleBinPurge(recycled.id, remaining)
        }
        for (recycledFolder in app.container.recycledFolderStore.getAll()) {
            val remaining = (recycledFolder.expiryTimestamp - now).coerceAtLeast(0L)
            scheduler.scheduleRecycleBinFolderPurge(recycledFolder.id, remaining)
        }

        return Result.success()
    }
}
