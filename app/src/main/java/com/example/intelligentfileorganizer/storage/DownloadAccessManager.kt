package com.example.intelligentfileorganizer.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.io.File

object DownloadAccessManager {
    fun hasDownloadAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

    fun settingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Returns all potential document incoming roots:
     * 1. Standard Downloads directory
     * 2. WhatsApp documents (Android 11+ scoped storage / Android/media)
     * 3. WhatsApp Business documents (Android 11+)
     * 4. Legacy WhatsApp documents (Android 10 and older)
     */
    fun getMonitoredRoots(
        externalStorageDir: File = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: File("/storage/emulated/0"),
        downloadsDir: File = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull() ?: File(externalStorageDir, "Download")
    ): List<File> {
        val roots = mutableListOf<File>()
        
        // 1. Downloads
        roots.add(downloadsDir)

        // 2. WhatsApp Documents (Android 11+ standard)
        roots.add(File(externalStorageDir, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"))

        // 3. WhatsApp Business Documents (Android 11+ standard)
        roots.add(File(externalStorageDir, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Documents"))

        // 4. Legacy WhatsApp Documents
        roots.add(File(externalStorageDir, "WhatsApp/Media/WhatsApp Documents"))

        return roots
    }

    /**
     * Returns the roots that actually exist on disk and can be read.
     */
    fun getExistingMonitoredRoots(): List<File> =
        getMonitoredRoots().filter { it.exists() && it.isDirectory && it.canRead() }

    /**
     * Checks if a directory or path belongs to an excluded category (e.g. "Sent" or hidden/temp folders).
     */
    fun isExcludedDirectory(directory: File): Boolean {
        val name = directory.name
        if (name.startsWith(".") || name.equals("Sent", ignoreCase = true)) {
            return true
        }
        return false
    }

    /**
     * Checks if a file should be excluded from automatic organization (e.g. hidden files, temporary files,
     * or files residing within a "Sent" directory).
     */
    fun isExcludedFile(file: File): Boolean {
        val name = file.name
        if (name.startsWith(".") || name.endsWith(".tmp", ignoreCase = true) || name.endsWith(".crdownload", ignoreCase = true)) {
            return true
        }
        // Exclude if parent or any ancestor under root is "Sent"
        var parent: File? = file.parentFile
        while (parent != null) {
            if (parent.name.equals("Sent", ignoreCase = true) || parent.name.startsWith(".")) {
                return true
            }
            parent = parent.parentFile
        }
        return false
    }
}
