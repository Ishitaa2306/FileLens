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
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

interface MonitoringBoundaryProvider {
    fun isMonitoringEnabled(): Boolean
    fun isEligibleForAutomaticOrganization(file: File): Boolean
}

class DownloadMonitoringController(
    context: Context,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val rootsProvider: () -> List<File> = { DownloadAccessManager.getExistingMonitoredRoots() },
    private val workManagerProvider: () -> WorkManager? = { WorkManager.getInstance(context.applicationContext) },
    private val downloadAccessProvider: () -> Boolean = { DownloadAccessManager.hasDownloadAccess(context.applicationContext) }
) : MonitoringBoundaryProvider {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val workManager by lazy { workManagerProvider() }
    private val pendingObservedPaths = linkedSetOf<String>()

    @Synchronized
    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    override fun isMonitoringEnabled(): Boolean = isEnabled()

    @Synchronized
    fun isMonitoringOptedIn(): Boolean = preferences.getBoolean(KEY_OPTED_IN, false)

    @Synchronized
    fun getMonitoringActivationTimestamp(): Long = preferences.getLong(KEY_ACTIVATION_TIMESTAMP_MS, 0L)

    @Synchronized
    override fun isEligibleForAutomaticOrganization(file: File): Boolean {
        if (!isEnabled()) return false
        val sig = fileMetadataSignature(file)
        val ignored = preferences.getStringSet(KEY_IGNORED_PAUSE_SIGNATURES, emptySet()) ?: emptySet()
        if (sig in ignored) {
            Log.d(TAG, "Ignoring file ${file.name} downloaded during paused period.")
            return false
        }
        val activationTs = getMonitoringActivationTimestamp()
        if (activationTs > 0L) {
            val boundaryFloorSec = (activationTs / 1000L) * 1000L
            if (file.lastModified() < boundaryFloorSec) {
                Log.d(TAG, "Ignoring file ${file.name} modified (${file.lastModified()}) before resume boundary ($boundaryFloorSec).")
                return false
            }
        }
        return true
    }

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
        if (isEnabled() && hasDownloadAccess()) {
            initializeBaselineIfPossible()
            schedulePeriodicWork()
            if (!AutomaticDownloadMonitoringService.isRunning) {
                startMonitoringService()
            }
        } else {
            stopMonitoringService()
        }
    }

    private fun initializeBaselineIfPossible() {
        try {
            val roots = rootsProvider()
            if (roots.isNotEmpty()) {
                val baselineManager = InstallationBaselineManager(appContext)
                baselineManager.initializeBaselineSnapshot(roots)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not initialize baseline snapshot during monitoring refresh", error)
        }
    }

    fun enqueueManualDownloadScan() {
        workManager?.cancelUniqueWork(MANUAL_SCAN_CONTINUATION_WORK_NAME)
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(Data.Builder().putBoolean(KEY_MANUAL_SCAN, true).build())
            .build()
        workManager?.enqueueUniqueWork(
            MANUAL_SCAN_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    @Synchronized
    fun setEnabled(enabled: Boolean): Boolean {
        setMonitoringOptedIn(enabled)
        if (enabled && !hasDownloadAccess()) return false
        if (enabled) {
            val activationTs = clock()
            val currentIgnored = preferences.getStringSet(KEY_IGNORED_PAUSE_SIGNATURES, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            collectMetadataSignatures(rootsProvider(), currentIgnored)

            preferences.edit()
                .putBoolean(KEY_ENABLED, true)
                .putLong(KEY_ACTIVATION_TIMESTAMP_MS, activationTs)
                .putStringSet(KEY_IGNORED_PAUSE_SIGNATURES, currentIgnored)
                .commit()

            initializeBaselineIfPossible()
            schedulePeriodicWork()
            return if (!AutomaticDownloadMonitoringService.isRunning) {
                startMonitoringService()
            } else {
                true
            }
        } else {
            preferences.edit()
                .putBoolean(KEY_ENABLED, false)
                .commit()
            pendingObservedPaths.clear()
            stopMonitoringService()
            cancelAllMonitoringWork()
            return true
        }
    }

    private fun cancelAllMonitoringWork() {
        runCatching {
            val wm = workManager ?: return
            wm.cancelUniqueWork(ONE_TIME_WORK_NAME)
            wm.cancelUniqueWork(OBSERVED_FILE_WORK_NAME)
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(BACKFILL_WORK_NAME)
            wm.cancelUniqueWork(AUTOMATIC_SCAN_CONTINUATION_WORK_NAME)
            wm.cancelUniqueWork(MANUAL_SCAN_WORK_NAME)
            wm.cancelUniqueWork(MANUAL_SCAN_CONTINUATION_WORK_NAME)
        }
    }

    fun hasDownloadAccess(): Boolean = downloadAccessProvider()

    fun enqueueSavedFileReanalysis() {
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInputData(Data.Builder().putBoolean(KEY_REANALYZE_ALL, true).build())
            .build()
        workManager?.enqueueUniqueWork(
            REANALYSIS_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    @Synchronized
    private fun schedulePeriodicWork() {
        val wm = workManager ?: return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        wm.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DownloadReconciliationWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            )
                .setInitialDelay(PERIODIC_INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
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

    @Synchronized
    fun enqueueObservedFile(filePath: String) {
        if (!isEnabled()) return
        pendingObservedPaths.add(filePath)
        val snapshot = pendingObservedPaths.toTypedArray()
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInitialDelay(OBSERVED_DEBOUNCE_SECONDS, TimeUnit.SECONDS)
            .setInputData(Data.Builder().putStringArray(KEY_OBSERVED_PATHS, snapshot).build())
            .build()
        workManager?.enqueueUniqueWork(
            OBSERVED_FILE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    @Synchronized
    fun consumeObservedPaths(paths: Array<String>): List<String> {
        pendingObservedPaths.removeAll(paths.toSet())
        return paths.toList()
    }

    fun enqueueDownloadEventScan() {
        if (!isEnabled()) return
        val request = OneTimeWorkRequestBuilder<DownloadReconciliationWorker>()
            .setInitialDelay(EVENT_DEBOUNCE_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager?.enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun stopMonitoringService() {
        runCatching {
            appContext.stopService(Intent(appContext, AutomaticDownloadMonitoringService::class.java))
        }
    }

    private fun collectMetadataSignatures(roots: List<File>, outSignatures: MutableSet<String>) {
        val pending = ArrayDeque<Pair<File, Int>>()
        roots.forEach { root ->
            if (root.exists() && root.isDirectory && root.canRead()) {
                pending.add(root to 0)
            }
        }
        var visited = 0
        while (pending.isNotEmpty() && visited < MAX_SNAPSHOT_DIRS) {
            val (dir, depth) = pending.removeFirst()
            if (depth > MAX_SNAPSHOT_DEPTH ||
                Files.isSymbolicLink(dir.toPath()) ||
                DownloadAccessManager.isExcludedDirectory(dir)
            ) continue
            visited++
            dir.listFiles()?.forEach { child ->
                if (Files.isSymbolicLink(child.toPath())) return@forEach
                if (child.isDirectory) {
                    if (!DownloadAccessManager.isExcludedDirectory(child)) {
                        pending.add(child to depth + 1)
                    }
                } else if (child.isFile &&
                    MimeTypeUtils.isSupported(null, child.name) &&
                    !DownloadAccessManager.isExcludedFile(child)
                ) {
                    outSignatures.add(fileMetadataSignature(child))
                }
            }
        }
    }

    private fun fileMetadataSignature(file: File): String {
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return "$canonical|${file.length()}"
    }

    companion object {
        private const val PREFERENCES = "automatic_organization"
        private const val KEY_ENABLED = "downloads_monitoring_enabled"
        private const val KEY_OPTED_IN = "downloads_monitoring_opted_in"
        private const val KEY_ACTIVATION_TIMESTAMP_MS = "monitoring_activation_timestamp_ms"
        private const val KEY_IGNORED_PAUSE_SIGNATURES = "ignored_during_pause_signatures"
        private const val ONE_TIME_WORK_NAME = "download_reconciliation_event"
        private const val OBSERVED_FILE_WORK_NAME = "download_observed_file_event"
        private const val PERIODIC_WORK_NAME = "download_reconciliation_periodic"
        private const val BACKFILL_WORK_NAME = "existing_document_analysis_backfill"
        private const val REANALYSIS_WORK_NAME = "saved_document_reanalysis"
        private const val MANUAL_SCAN_WORK_NAME = "manual_download_scan"
        private const val MANUAL_SCAN_CONTINUATION_WORK_NAME = "manual_download_scan_continuation"
        private const val AUTOMATIC_SCAN_CONTINUATION_WORK_NAME = "automatic_download_scan_continuation"
        const val KEY_REANALYZE_ALL = "reanalysis_only"
        const val KEY_MANUAL_SCAN = "manual_download_scan"
        const val KEY_OBSERVED_PATHS = "observed_file_paths"
        private const val PERIODIC_INTERVAL_MINUTES = 15L
        private const val EVENT_DEBOUNCE_SECONDS = 8L
        private const val OBSERVED_DEBOUNCE_SECONDS = 2L
        private const val MAX_SNAPSHOT_DIRS = 500
        private const val MAX_SNAPSHOT_DEPTH = 8
        private const val TAG = "DownloadMonitoring"
    }
}
