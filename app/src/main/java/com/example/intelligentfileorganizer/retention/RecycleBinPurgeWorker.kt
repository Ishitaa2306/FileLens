package com.example.intelligentfileorganizer.retention

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.intelligentfileorganizer.FileOrganizerApp

class RecycleBinPurgeWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FileOrganizerApp ?: return Result.failure()
        app.container.fileRepository.purgeExpiredRecycleBinFiles()
        return Result.success()
    }
}
