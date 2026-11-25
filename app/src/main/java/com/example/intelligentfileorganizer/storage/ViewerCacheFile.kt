package com.example.intelligentfileorganizer.storage

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

private const val COPY_BUFFER_SIZE = 8 * 1024

internal fun copyViewerUriToCache(
    contentResolver: ContentResolver,
    uri: Uri,
    cacheDirectory: File,
    prefix: String,
    suffix: String,
    maxBytes: Long = Long.MAX_VALUE
): File {
    require(maxBytes > 0)
    val cachedFile = File.createTempFile(prefix, suffix, cacheDirectory)
    try {
        val input = contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("The selected document URI did not provide readable data.")
        input.use { source ->
            FileOutputStream(cachedFile).use { destination ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                var copiedBytes = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read.toLong() > maxBytes - copiedBytes) {
                        throw IOException("The document exceeds the viewer's size limit.")
                    }
                    destination.write(buffer, 0, read)
                    copiedBytes += read
                }
            }
        }
        return cachedFile
    } catch (error: Throwable) {
        cachedFile.delete()
        throw error
    }
}
