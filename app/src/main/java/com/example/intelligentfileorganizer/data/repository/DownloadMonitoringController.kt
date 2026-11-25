package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import java.util.concurrent.TimeUnit

class DownloadMonitoringController(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val workManager by lazy { WorkManager.getInstance(appContext) }

    @Synchronized
    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    @Synchronized
    fun isMonitoringOptedIn(): Boolean = preferences.getBoolean(KEY_OPTED_IN, false)

    @Synchronized
    fun setMonitoringOptedIn(optedIn: Boolean) {
        preferences.edit().putBoolean(KEY_OPTED_IN, optedIn).apply()
    }

    @Synchronized
    fun refresh() {
        if (isMonitoringOptedIn() && hasDownloadAccess() && !isEnabled()) {
            setEnabled(true)
            return
        }
        if (isEnabled() && hasDownloadAccess()) {
            initializeBaselineIfPossible()
            schedulePeriodicWork()
            enqueueScan()
        } else {
            stopMonitoringService()
        }
    }

    @Synchronized
    fun resumeFromForeground() {
        if (isMonitoringOptedIn() && hasDownloadAccess() && !isEnabled()) {
            setEnabled(true)
            return
        }
        refresh()
        if (isEnabled() && hasDownloadAccess()) {
            initializeBaselineIfPossible()
            startMonitoringService()
        }
    }

    private fun initializeBaselineIfPossible() {
        try {
            val roots = DownloadAccessManager.getExistingMonitoredRoots()
            if (roots.isNotEmpty()) {
                val baselineManager = InstallationBaselineManager(appContext)
                baselineManager.initializeBaselineSnapshot(roots)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not initialize baseline snapshot during monitoring refresh", error)
        }
    }

    fun enqueueManualDownloadScan() {
        workManager.cancelUniqueWork(MANUAL_SCAN_CONTINUATION_WORK_NAME)
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(Data.Builder().putBoolean(KEY_MANUAL_SCAN, true).build())
            .build()
        workManager.enqueueUniqueWork(
            MANUAL_SCAN_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    @Synchronized
    fun setEnabled(enabled: Boolean): Boolean {
        setMonitoringOptedIn(enabled)
        if (enabled && !hasDownloadAccess()) return false
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            initializeBaselineIfPossible()
            schedulePeriodicWork()
            enqueueScan()
            return startMonitoringService()
        } else {
            stopMonitoringService()
            workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(BACKFILL_WORK_NAME)
            workManager.cancelUniqueWork(AUTOMATIC_SCAN_CONTINUATION_WORK_NAME)
        }
        return true
    }

    fun hasDownloadAccess(): Boolean = DownloadAccessManager.hasDownloadAccess(appContext)

    fun enqueueSavedFileReanalysis() {
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(Data.Builder().putBoolean(KEY_REANALYZE_ALL, true).build())
            .build()
        workManager.enqueueUniqueWork(
            REANALYSIS_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    @Synchronized
    private fun schedulePeriodicWork() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DownloadReconciliationWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            ).setConstraints(constraints).build()
        )
    }

    private fun startMonitoringService(): Boolean {
        val intent = Intent(appContext, AutomaticDownloadMonitoringService::class.java)
        return try {
            ContextCompat.startForegroundService(appContext, intent)
            true
        } catch (error: IllegalStateException) {
            Log.e(TAG, "Android did not allow continuous Downloads monitoring to start.", error)
            false
        } catch (error: SecurityException) {
            Log.e(TAG, "The Downloads monitoring service is missing a required permission.", error)
            false
        }
    }

    private fun enqueueScan() {
        if (!isEnabled()) return
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInitialDelay(EVENT_DEBOUNCE_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun enqueueDownloadEventScan() {
        enqueueScan()
    }

    private fun stopMonitoringService() {
        appContext.stopService(Intent(appContext, AutomaticDownloadMonitoringService::class.java))
    }

    companion object {
        private const val PREFERENCES = "automatic_organization"
        private const val KEY_ENABLED = "downloads_monitoring_enabled"
        private const val KEY_OPTED_IN = "downloads_monitoring_opted_in"
        private const val ONE_TIME_WORK_NAME = "download_reconciliation_event"
        private const val PERIODIC_WORK_NAME = "download_reconciliation_periodic"
        private const val BACKFILL_WORK_NAME = "existing_document_analysis_backfill"
        private const val REANALYSIS_WORK_NAME = "saved_document_reanalysis"
        private const val MANUAL_SCAN_WORK_NAME = "manual_download_scan"
        private const val MANUAL_SCAN_CONTINUATION_WORK_NAME = "manual_download_scan_continuation"
        private const val AUTOMATIC_SCAN_CONTINUATION_WORK_NAME = "automatic_download_scan_continuation"
        const val KEY_REANALYZE_ALL = "reanalysis_only"
        const val KEY_MANUAL_SCAN = "manual_download_scan"
        private const val PERIODIC_INTERVAL_MINUTES = 15L
        private const val EVENT_DEBOUNCE_SECONDS = 8L
        private const val TAG = "DownloadMonitoring"
    }
}
