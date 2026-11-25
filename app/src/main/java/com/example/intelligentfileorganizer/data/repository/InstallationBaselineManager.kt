package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class InstallationBaselineManager(
    private val context: Context,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getInstallationBaseline(): Long {
        val saved = preferences.getLong(KEY_BASELINE_TIMESTAMP, 0L)
        if (saved > 0L) {
            return saved
        }

        val firstInstallTime = runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).firstInstallTime
            } else {
                pm.getPackageInfo(context.packageName, 0).firstInstallTime
            }
        }.getOrDefault(0L)

        val baseline = if (firstInstallTime > 0L) firstInstallTime else clock()
        preferences.edit().putLong(KEY_BASELINE_TIMESTAMP, baseline).apply()
        return baseline
    }

    @Synchronized
    fun isBaselineInitialized(): Boolean {
        return preferences.getBoolean(KEY_BASELINE_INITIALIZED, false)
    }

    /**
     * Initializes the baseline snapshot of files existing in the given root directory.
     * This snapshot is taken once when Downloads monitoring/access is first initialized or enabled.
     * It persists across app restarts, service restarts, and worker executions.
     */
    @Synchronized
    fun initializeBaselineSnapshot(roots: List<File>): Boolean {
        if (isBaselineInitialized()) {
            return true
        }

        val baselineTime = getInstallationBaseline()
        val snapshotKeys = mutableSetOf<String>()
        var foundAny = false

        for (root in roots) {
            try {
                if (root.exists() && root.isDirectory && root.canRead()) {
                    collectFileSignatures(root, snapshotKeys, 0)
                    foundAny = true
                }
            } catch (error: Exception) {
                Log.e(TAG, "Error while capturing baseline snapshot for root: ${root.path}", error)
            }
        }

        if (foundAny) {
            preferences.edit()
                .putStringSet(KEY_BASELINE_FILE_KEYS, snapshotKeys)
                .putBoolean(KEY_BASELINE_INITIALIZED, true)
                .putLong(KEY_BASELINE_TIMESTAMP, baselineTime)
                .apply()
            Log.i(TAG, "Baseline snapshot initialized with ${snapshotKeys.size} pre-existing files across roots.")
            return true
        }
        return false
    }

    @Synchronized
    fun initializeBaselineSnapshot(downloadsRoot: File): Boolean =
        initializeBaselineSnapshot(listOf(downloadsRoot))

    /**
     * Replaces or explicitly seeds the baseline snapshot with a set of files (useful for tests
     * or controlled setups).
     */
    @Synchronized
    fun seedBaselineFiles(files: Collection<File>) {
        val snapshotKeys = files.mapTo(mutableSetOf()) { fileSignature(it) }
        val baselineTime = getInstallationBaseline()
        preferences.edit()
            .putStringSet(KEY_BASELINE_FILE_KEYS, snapshotKeys)
            .putBoolean(KEY_BASELINE_INITIALIZED, true)
            .putLong(KEY_BASELINE_TIMESTAMP, baselineTime)
            .apply()
        Log.i(TAG, "Baseline snapshot explicitly seeded with ${snapshotKeys.size} files.")
    }

    /**
     * Checks if a file was downloaded or arrived after the installation baseline.
     *
     * 1. If baseline snapshot is initialized:
     *    - If file signature is in the baseline snapshot, it's a pre-existing file -> return false.
     *    - Otherwise, it is a newly arrived file -> return true!
     *
     * 2. If baseline snapshot is not yet initialized (e.g. first scan before explicit snapshot call):
     *    - Fails safely by attempting initialization or checking timestamps.
     */
    fun isDownloadedAfterBaseline(file: File): Boolean {
        // Ensure baseline timestamp is recorded
        val baselineTimestamp = getInstallationBaseline()

        if (isBaselineInitialized()) {
            val snapshotKeys = preferences.getStringSet(KEY_BASELINE_FILE_KEYS, emptySet()) ?: emptySet()
            val sig = fileSignature(file)
            val nameSizeSig = fileNameSizeSignature(file)

            if (snapshotKeys.contains(sig) || snapshotKeys.contains(nameSizeSig)) {
                Log.d(TAG, "File ${file.name} matches baseline snapshot (pre-existing file). Skipping.")
                return false
            }

            // Also check MediaStore DATE_ADDED if available
            val mediaStoreDateAdded = queryMediaStoreDateAdded(file)
            if (mediaStoreDateAdded != null && mediaStoreDateAdded > 0L) {
                if (mediaStoreDateAdded < baselineTimestamp) {
                    Log.d(TAG, "File ${file.name} MediaStore dateAdded ($mediaStoreDateAdded) is before baseline ($baselineTimestamp). Skipping.")
                    return false
                }
            }

            Log.d(TAG, "File ${file.name} is not in baseline snapshot -> accepted as new download.")
            return true
        }

        // If snapshot has not been initialized yet, attempt to initialize it safely with monitored roots
        val roots = com.example.intelligentfileorganizer.storage.DownloadAccessManager.getExistingMonitoredRoots()
        if (roots.isNotEmpty()) {
            val initialized = initializeBaselineSnapshot(roots)
            if (initialized) {
                return isDownloadedAfterBaseline(file)
            }
        }

        // Fallback: If snapshot could not be initialized, fail safe.
        // Check MediaStore date added or creation time if newer than baseline.
        val mediaStoreDateAdded = queryMediaStoreDateAdded(file)
        if (mediaStoreDateAdded != null && mediaStoreDateAdded > 0L) {
            return mediaStoreDateAdded >= baselineTimestamp
        }

        val lastModified = file.lastModified()
        val nioCreationTime = runCatching {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime().toMillis()
        }.getOrDefault(0L)

        if (lastModified >= baselineTimestamp || nioCreationTime >= baselineTimestamp) {
            return true
        }

        Log.w(TAG, "Baseline uninitialized and ${file.name} cannot be verified as new. Failing safe.")
        return false
    }

    /**
     * Robust composite signature for a file in the baseline.
     * Incorporates canonical/relative path, file name, and file size.
     */
    fun fileSignature(file: File): String {
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        val length = file.length()
        return "$canonical|$length"
    }

    /**
     * Fallback secondary signature based on name and size to guard against path format variations.
     */
    fun fileNameSizeSignature(file: File): String {
        return "${file.name}|${file.length()}"
    }

    private fun collectFileSignatures(directory: File, signatures: MutableSet<String>, depth: Int) {
        if (depth > MAX_BASELINE_DIRECTORY_DEPTH || Files.isSymbolicLink(directory.toPath()) ||
            com.example.intelligentfileorganizer.storage.DownloadAccessManager.isExcludedDirectory(directory)
        ) return
        val children = directory.listFiles() ?: return
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) continue
            if (child.isDirectory) {
                if (!com.example.intelligentfileorganizer.storage.DownloadAccessManager.isExcludedDirectory(child)) {
                    collectFileSignatures(child, signatures, depth + 1)
                }
            } else if (child.isFile && MimeTypeUtils.isSupported(null, child.name)) {
                if (!com.example.intelligentfileorganizer.storage.DownloadAccessManager.isExcludedFile(child)) {
                    signatures.add(fileSignature(child))
                    signatures.add(fileNameSizeSignature(child))
                }
            }
        }
    }

    private fun queryMediaStoreDateAdded(file: File): Long? {
        return try {
            val projection = arrayOf(MediaStore.MediaColumns.DATE_ADDED)
            val selection = "${MediaStore.MediaColumns.DATA} = ?"
            val selectionArgs = arrayOf(file.canonicalPath)
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dateAddedSec = cursor.getLong(0)
                    if (dateAddedSec > 0L) dateAddedSec * 1000L else null
                } else {
                    null
                }
            }
        } catch (error: Exception) {
            Log.d(TAG, "MediaStore lookup not available for ${file.name}", error)
            null
        }
    }

    companion object {
        const val PREFERENCES_NAME = "installation_baseline_prefs"
        const val KEY_BASELINE_TIMESTAMP = "app_first_install_baseline_timestamp"
        const val KEY_BASELINE_INITIALIZED = "baseline_snapshot_initialized"
        const val KEY_BASELINE_FILE_KEYS = "baseline_snapshot_file_keys"
        private const val MAX_BASELINE_DIRECTORY_DEPTH = 8
        private const val TAG = "InstallationBaseline"
    }
}
