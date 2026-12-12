package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import kotlinx.coroutines.CancellationException
import java.io.File

class DownloadReconciliationWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? FileOrganizerApp
            ?: return Result.failure()
        val controller = app.container.downloadMonitoringController
        val reanalysisOnly = inputData.getBoolean(
            DownloadMonitoringController.KEY_REANALYZE_ALL,
            false
        )
        val manualScan = inputData.getBoolean(
            DownloadMonitoringController.KEY_MANUAL_SCAN,
            false
        )
        val observedPaths = inputData.getStringArray(DownloadMonitoringController.KEY_OBSERVED_PATHS)

        if (!reanalysisOnly && !manualScan &&
            (!controller.isEnabled() || !DownloadAccessManager.hasDownloadAccess(applicationContext))
        ) return Result.success()

        if (!reanalysisOnly && !DownloadAccessManager.hasDownloadAccess(applicationContext)) {
            return Result.success()
        }

        return try {
            app.container.automaticOrganizationRepository.pruneOldHistory()

            if (!observedPaths.isNullOrEmpty()) {
                val paths = controller.consumeObservedPaths(observedPaths)
                app.container.automaticOrganizationRepository.organizeObservedFiles(
                    paths.map { File(it) }
                )
                return Result.success()
            }

            val batch = app.container.automaticOrganizationRepository.analyzeExistingFiles(
                afterFileId = inputData.getLong(KEY_LAST_FILE_ID, 0L),
                forceReanalysis = reanalysisOnly
            )
            if (reanalysisOnly) {
                if (batch.hasMoreFiles) enqueueNextBatch(batch.lastProcessedFileId, true)
                return Result.success()
            }
            when (
                val scan = app.container.automaticOrganizationRepository.scanDownloads(
                    afterPath = inputData.getString(KEY_LAST_DOWNLOAD_PATH)
                )
            ) {
                is com.example.intelligentfileorganizer.util.AppResult.Success -> {
                    if (batch.hasMoreFiles) enqueueNextBatch(batch.lastProcessedFileId, false)
                    if (scan.data.hasMoreFiles) {
                        enqueueNextDownloadBatch(scan.data.lastProcessedPath.orEmpty(), manualScan)
                    }
                    if (scan.data.reachedSafetyLimit && !scan.data.hasMoreFiles) {
                        app.container.notifier.notifyNeedsAttention(
                            "Downloads scan",
                            "A safety limit was reached; some deeply nested or additional files may remain unscanned.",
                            "downloads-scan-safety-limit"
                        )
                    }
                    Result.success()
                }
                is com.example.intelligentfileorganizer.util.AppResult.Error -> {
                    Log.w(TAG, scan.message, scan.cause)
                    Result.success()
                }
                com.example.intelligentfileorganizer.util.AppResult.Loading -> Result.retry()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Download reconciliation failed.", error)
            Result.retry()
        }
    }

    private fun enqueueNextBatch(lastProcessedFileId: Long, reanalysisOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(
                Data.Builder()
                    .putLong(KEY_LAST_FILE_ID, lastProcessedFileId)
                    .putBoolean(DownloadMonitoringController.KEY_REANALYZE_ALL, reanalysisOnly)
                    .build()
            )
            .setInitialDelay(BACKFILL_DELAY_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            if (reanalysisOnly) REANALYSIS_WORK_NAME else BACKFILL_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    private fun enqueueNextDownloadBatch(lastProcessedPath: String, manualScan: Boolean) {
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(
                Data.Builder()
                    .putString(KEY_LAST_DOWNLOAD_PATH, lastProcessedPath)
                    .putBoolean(DownloadMonitoringController.KEY_MANUAL_SCAN, manualScan)
                    .build()
            )
            .setInitialDelay(BACKFILL_DELAY_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            if (manualScan) MANUAL_SCAN_CONTINUATION_WORK_NAME
            else AUTOMATIC_SCAN_CONTINUATION_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    companion object {
        private const val TAG = "DownloadReconciliation"
        private const val BACKFILL_DELAY_SECONDS = 20L
        private const val BACKFILL_WORK_NAME = "existing_document_analysis_backfill"
        private const val REANALYSIS_WORK_NAME = "saved_document_reanalysis"
        private const val KEY_LAST_FILE_ID = "last_processed_file_id"
        private const val MANUAL_SCAN_CONTINUATION_WORK_NAME = "manual_download_scan_continuation"
        private const val AUTOMATIC_SCAN_CONTINUATION_WORK_NAME = "automatic_download_scan_continuation"
        private const val KEY_LAST_DOWNLOAD_PATH = "last_processed_download_path"
    }
}
