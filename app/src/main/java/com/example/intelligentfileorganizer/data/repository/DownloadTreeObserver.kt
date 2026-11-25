package com.example.intelligentfileorganizer.data.repository

import android.os.FileObserver
import android.util.Log
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import java.io.File
import java.nio.file.Files

class DownloadTreeObserver(
    private val roots: List<File>,
    private val onDownloadChanged: () -> Unit
) {
    constructor(root: File, onDownloadChanged: () -> Unit) : this(listOf(root), onDownloadChanged)

    private val observers = mutableMapOf<String, FileObserver>()
    @Volatile
    private var running = false

    @Synchronized
    fun start() {
        if (running) return
        running = true
        roots.forEach { root ->
            if (root.exists() && root.isDirectory && root.canRead()) {
                watchRecursively(root, 0)
            }
        }
    }

    @Synchronized
    fun stop() {
        running = false
        observers.values.forEach(FileObserver::stopWatching)
        observers.clear()
    }

    @Synchronized
    private fun watchRecursively(directory: File, depth: Int) {
        if (!running || depth > MAX_DEPTH || !directory.isDirectory ||
            Files.isSymbolicLink(directory.toPath()) ||
            DownloadAccessManager.isExcludedDirectory(directory)
        ) return
        val canonical = try {
            directory.canonicalPath
        } catch (error: Exception) {
            Log.w(TAG, "Could not resolve a directory: ${directory.path}", error)
            return
        }
        if (canonical in observers) return

        val observer = object : FileObserver(
            directory.absolutePath,
            CREATE or MOVED_TO or CLOSE_WRITE
        ) {
            override fun onEvent(event: Int, path: String?) {
                if (path == null || !running) return
                val changed = File(directory, path)
                if (event and (CREATE or MOVED_TO) != 0 && changed.isDirectory) {
                    if (!DownloadAccessManager.isExcludedDirectory(changed)) {
                        synchronized(this@DownloadTreeObserver) {
                            watchRecursively(changed, depth + 1)
                        }
                    }
                } else if (event and (MOVED_TO or CLOSE_WRITE) != 0) {
                    if (!DownloadAccessManager.isExcludedFile(changed)) {
                        onDownloadChanged()
                    }
                }
            }
        }
        observer.startWatching()
        observers[canonical] = observer

        directory.listFiles()?.forEach { child ->
            if (child.isDirectory && !Files.isSymbolicLink(child.toPath()) && !DownloadAccessManager.isExcludedDirectory(child)) {
                watchRecursively(child, depth + 1)
            }
        }
    }

    companion object {
        private const val MAX_DEPTH = 8
        private const val TAG = "DownloadTreeObserver"
    }
}
