package com.example.intelligentfileorganizer.data.repository

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import com.example.intelligentfileorganizer.FileOrganizerApp
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutomaticDownloadMonitoringService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var observer: DownloadTreeObserver? = null
    private val app: FileOrganizerApp
        get() = application as FileOrganizerApp

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForegroundService()

        if (!app.container.downloadMonitoringController.isEnabled() ||
            !DownloadAccessManager.hasDownloadAccess(this)
        ) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        if (observer == null) {
            val roots = DownloadAccessManager.getExistingMonitoredRoots()
            if (roots.isEmpty()) {
                app.container.notifier.notifyNeedsAttention(
                    "Downloads monitoring",
                    "Monitored document folders cannot be accessed. Periodic scanning may still retry.",
                    "downloads-monitoring-access"
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelfResult(startId)
                return START_NOT_STICKY
            }

            val downloadObserver = DownloadTreeObserver(roots) {
                app.container.downloadMonitoringController.enqueueDownloadEventScan()
            }
            observer = downloadObserver
            serviceScope.launch {
                try {
                    downloadObserver.start()
                    app.container.downloadMonitoringController.enqueueDownloadEventScan()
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
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observer?.stop()
        observer = null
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

    private companion object {
        const val TAG = "DownloadMonitorService"
    }
}
