package com.example.intelligentfileorganizer.storage

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewerCacheFileTest {

    @Test
    fun sourceUriCanBeCopiedToSeekableAppPrivateCacheFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File.createTempFile("viewer-source-", ".pdf", context.cacheDir)
        val contents = "%PDF-1.4\nsample".toByteArray()
        source.writeBytes(contents)

        try {
            val cached = copyViewerUriToCache(
                context.contentResolver,
                Uri.fromFile(source),
                context.cacheDir,
                "viewer-copy-",
                ".pdf"
            )
            try {
                assertArrayEquals(contents, cached.readBytes())
            } finally {
                assertTrue(cached.delete())
            }
        } finally {
            source.delete()
        }
    }

    @Test
    fun unreadableSourceDoesNotLeavePartialCacheFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val before = context.cacheDir.listFiles()
            .orEmpty()
            .map { it.name }
            .toSet()

        try {
            copyViewerUriToCache(
                context.contentResolver,
                Uri.fromFile(File(context.cacheDir, "missing-viewer-source.pdf")),
                context.cacheDir,
                "viewer-copy-",
                ".pdf"
            )
        } catch (_: FileNotFoundException) {
            val after = context.cacheDir.listFiles()
                .orEmpty()
                .map { it.name }
                .toSet()
            assertTrue(after.subtract(before).isEmpty())
            return
        }
        throw AssertionError("Missing source should fail.")
    }
}
