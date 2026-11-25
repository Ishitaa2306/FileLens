package com.example.intelligentfileorganizer.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ViewerContentLoaderAndroidTest {

    @Test
    fun bitmapFactoryLoadsImageFromUriAndKeepsItWithinBounds() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File.createTempFile("viewer-image-", ".png", context.cacheDir)
        val original = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        try {
            FileOutputStream(source).use { output ->
                check(original.compress(Bitmap.CompressFormat.PNG, 100, output))
            }

            val decoded = ViewerContentLoader(context.contentResolver).loadImage(
                Uri.fromFile(source),
                maxLongEdge = 64,
                maxPixels = 4_096
            )
            try {
                assertEquals(60, decoded.width)
                assertEquals(40, decoded.height)
                assertEquals(2_400, decoded.width * decoded.height)
            } finally {
                decoded.recycle()
            }
        } finally {
            original.recycle()
            source.delete()
        }
    }
}
