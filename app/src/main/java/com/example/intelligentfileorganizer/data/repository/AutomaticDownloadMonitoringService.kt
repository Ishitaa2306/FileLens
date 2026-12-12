package com.example.intelligentfileorganizer.data.repository

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class AutomaticDownloadMonitoringService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var observer: DownloadTreeObserver? = null
    private var mediaStoreObserver: ContentObserver? = null
    private var startedForeground = false
    private val app: FileOrganizerApp
        get() = application as FileOrganizerApp

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startedForeground) {
            startAsForegroundService()
            startedForeground = true
        }

        if (!app.container.downloadMonitoringController.isEnabled() ||
            !DownloadAccessManager.hasDownloadAccess(this)
        ) {
            isRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        isRunning = true

        if (observer == null) {
            val roots = DownloadAccessManager.getExistingMonitoredRoots()
            if (roots.isEmpty()) {
                app.container.notifier.notifyNeedsAttention(
                    "Downloads monitoring",
                    "Monitored document folders cannot be accessed. Periodic scanning may still retry.",
                    "downloads-monitoring-access"
                )
                isRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelfResult(startId)
                return START_NOT_STICKY
            }

            val downloadObserver = DownloadTreeObserver(roots) { changedFile ->
                if (app.container.downloadMonitoringController.isEnabled()) {
                    app.container.downloadMonitoringController.enqueueObservedFile(changedFile.canonicalPath)
                }
            }
            observer = downloadObserver
            registerMediaStoreObserver()

            serviceScope.launch {
                try {
                    downloadObserver.start()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e(TAG, "Could not observe the Downloads directory.", error)
                    app.container.notifier.notifyNeedsAttention(
                        "Downloads monitoring",
                        "Continuous monitoring could not start. Periodic scanning remains scheduled.",
                        "downloads-monitoring-start-failed"
                    )
                    observer = null
                    isRunning = false
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun registerMediaStoreObserver() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || mediaStoreObserver != null) return
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (!app.container.downloadMonitoringController.isEnabled()) return
                serviceScope.launch {
                    queryCompletedDownloadPath(uri)?.let { path ->
                        app.container.downloadMonitoringController.enqueueObservedFile(path)
                    }
                }
            }
        }
        mediaStoreObserver = contentObserver
        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                true,
                contentObserver
            )
        }
    }

    private fun queryCompletedDownloadPath(uri: Uri?): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val targetUri = uri ?: MediaStore.Downloads.EXTERNAL_CONTENT_URI
        return try {
            val projection = arrayOf(
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.DATE_MODIFIED
            )
            val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            contentResolver.query(targetUri, projection, null, null, sortOrder)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val pendingIdx = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                    if (pendingIdx != -1 && cursor.getInt(pendingIdx) == 1) continue
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val path = if (dataIdx != -1) cursor.getString(dataIdx) else null
                    if (!path.isNullOrBlank()) {
                        val file = File(path)
                        if (file.isFile && !DownloadAccessManager.isExcludedFile(file) &&
                            app.container.downloadMonitoringController.isEligibleForAutomaticOrganization(file)
                        ) {
                            return file.canonicalPath
                        }
                    }
                    if (uri == null) break
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        isRunning = false
        startedForeground = false
        observer?.stop()
        observer = null
        mediaStoreObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        mediaStoreObserver = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForegroundService() {
        val notification = app.container.notifier.monitoringNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                DownloadNotificationManager.MONITORING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(DownloadNotificationManager.MONITORING_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "DownloadMonitorService"

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
