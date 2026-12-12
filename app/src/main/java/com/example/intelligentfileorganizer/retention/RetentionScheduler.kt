package com.example.intelligentfileorganizer.retention

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class RetentionScheduler(private val context: Context) {

    private val workManager by lazy { WorkManager.getInstance(context) }

    companion object {
        fun getWorkName(fileId: Long): String = "retention_timer_file_$fileId"
        fun getRecyclePurgeWorkName(fileId: Long): String = "recycle_bin_purge_file_$fileId"
        fun getRecycleFolderPurgeWorkName(binFolderId: String): String = "recycle_bin_purge_folder_$binFolderId"
        const val RECYCLE_BIN_PURGE_DAYS = 30L
    }

    /**
     * Schedules permanent deletion of a recycled file after 30 days.
     */
    fun scheduleRecycleBinPurge(
        fileId: Long,
        delayMillis: Long = TimeUnit.DAYS.toMillis(RECYCLE_BIN_PURGE_DAYS)
    ) {
        val workName = getRecyclePurgeWorkName(fileId)
        workManager.cancelUniqueWork(workName)
        val request = OneTimeWorkRequestBuilder<RecycleBinPurgeWorker>()
            .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelRecycleBinPurge(fileId: Long) {
        workManager.cancelUniqueWork(getRecyclePurgeWorkName(fileId))
    }

    fun scheduleRecycleBinFolderPurge(
        binFolderId: String,
        delayMillis: Long = TimeUnit.DAYS.toMillis(RECYCLE_BIN_PURGE_DAYS)
    ) {
        val workName = getRecycleFolderPurgeWorkName(binFolderId)
        workManager.cancelUniqueWork(workName)
        val request = OneTimeWorkRequestBuilder<RecycleBinPurgeWorker>()
            .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelRecycleBinFolderPurge(binFolderId: String) {
        workManager.cancelUniqueWork(getRecycleFolderPurgeWorkName(binFolderId))
    }

    /**
     * Schedules a one-time worker to check and alert when a document expires.
     */
    fun scheduleTimer(fileId: Long, delayMillis: Long) {
        val workName = getWorkName(fileId)
        workManager.cancelUniqueWork(workName)

        val cappedDelay = delayMillis.coerceAtLeast(0L)

        val request = OneTimeWorkRequestBuilder<RetentionWorker>()
            .setInitialDelay(cappedDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(RetentionWorker.KEY_FILE_ID to fileId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /**
     * Schedules a "Remind Me Later" delay (e.g. 24 hours).
     */
    fun scheduleReminder(fileId: Long, delayHours: Long = 24) {
        scheduleTimer(fileId, TimeUnit.HOURS.toMillis(delayHours))
    }

    /**
     * Cancels any scheduled work for this file.
     */
    fun cancelTimer(fileId: Long) {
        val workName = getWorkName(fileId)
        workManager.cancelUniqueWork(workName)
    }
}
