package com.example.intelligentfileorganizer.storage

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.io.FileNotFoundException
import kotlin.math.max
import kotlin.math.min

enum class FilePreviewKind {
    PDF,
    IMAGE,
    TEXT,
    WORD,
    SPREADSHEET,
    PRESENTATION,
    UNSUPPORTED
}

data class BoundedTextPreview(
    val text: String,
    val truncated: Boolean
)

data class ViewerImageOrientation(
    val rotationDegrees: Int,
    val flipHorizontally: Boolean
)

fun resolveFilePreviewKind(mimeType: String, fileName: String): FilePreviewKind {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return when {
        mimeType.equals("application/pdf", ignoreCase = true) || extension == "pdf" ->
            FilePreviewKind.PDF
        mimeType.startsWith("image/", ignoreCase = true) ||
            extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "heic", "heif", "avif") -> FilePreviewKind.IMAGE
        mimeType.startsWith("text/", ignoreCase = true) ||
            extension in setOf("txt", "csv", "log", "md") -> FilePreviewKind.TEXT
        mimeType.equals("application/msword", ignoreCase = true) ||
            mimeType.equals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ignoreCase = true
            ) || extension in setOf("doc", "docx") -> FilePreviewKind.WORD
        mimeType.equals("application/vnd.ms-excel", ignoreCase = true) ||
            mimeType.equals(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                ignoreCase = true
            ) || extension in setOf("xls", "xlsx") -> FilePreviewKind.SPREADSHEET
        mimeType.equals("application/vnd.ms-powerpoint", ignoreCase = true) ||
            mimeType.equals(
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                ignoreCase = true
            ) || extension in setOf("ppt", "pptx") -> FilePreviewKind.PRESENTATION
        else -> FilePreviewKind.UNSUPPORTED
    }
}

fun calculateViewerImageSampleSize(
    width: Int,
    height: Int,
    maxLongEdge: Int,
    maxPixels: Long
): Int {
    require(width > 0 && height > 0 && maxLongEdge > 0 && maxPixels > 0)
    var sampleSize = 1
    while (sampledDimension(width, sampleSize) > maxLongEdge ||
        sampledDimension(height, sampleSize) > maxLongEdge ||
        sampledDimension(width, sampleSize).toLong() * sampledDimension(height, sampleSize) > maxPixels
    ) {
        if (sampleSize > Int.MAX_VALUE / 2) return sampleSize
        sampleSize *= 2
    }
    return sampleSize
}

fun calculateViewerImageDimensions(
    width: Int,
    height: Int,
    maxLongEdge: Int,
    maxPixels: Long
): Pair<Int, Int> {
    require(width > 0 && height > 0 && maxLongEdge > 0 && maxPixels > 0)
    val dimensionScale = min(
        1.0,
        maxLongEdge.toDouble() / max(width, height)
    )
    val pixelScale = min(
        1.0,
        kotlin.math.sqrt(maxPixels.toDouble() / (width.toDouble() * height))
    )
    val scale = min(dimensionScale, pixelScale)
    return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
}

fun viewerImageOrientation(orientation: Int): ViewerImageOrientation = when (orientation) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ViewerImageOrientation(0, true)
    ExifInterface.ORIENTATION_ROTATE_180 -> ViewerImageOrientation(180, false)
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> ViewerImageOrientation(180, true)
    ExifInterface.ORIENTATION_TRANSPOSE -> ViewerImageOrientation(90, true)
    ExifInterface.ORIENTATION_ROTATE_90 -> ViewerImageOrientation(90, false)
    ExifInterface.ORIENTATION_TRANSVERSE -> ViewerImageOrientation(270, true)
    ExifInterface.ORIENTATION_ROTATE_270 -> ViewerImageOrientation(270, false)
    else -> ViewerImageOrientation(0, false)
}

fun readBoundedText(reader: Reader, maxCharacters: Int): BoundedTextPreview {
    require(maxCharacters > 0)
    val builder = StringBuilder(min(maxCharacters, TEXT_PREVIEW_INITIAL_CAPACITY))
    val buffer = CharArray(TEXT_PREVIEW_BUFFER_SIZE)
    while (builder.length < maxCharacters) {
        val read = reader.read(buffer, 0, min(buffer.size, maxCharacters - builder.length))
        if (read < 0) return BoundedTextPreview(builder.toString(), truncated = false)
        builder.append(buffer, 0, read)
    }
    val hasMore = reader.read() >= 0
    return BoundedTextPreview(builder.toString(), truncated = hasMore)
}

class ViewerContentLoader(private val contentResolver: ContentResolver) {

    suspend fun loadImage(
        uri: Uri,
        maxLongEdge: Int = MAX_IMAGE_LONG_EDGE,
        maxPixels: Long = MAX_IMAGE_PIXELS
    ): Bitmap {
        val bitmap = withContext(NonCancellable + Dispatchers.IO) {
            loadImageBlocking(uri, maxLongEdge, maxPixels)
        }
        return try {
            currentCoroutineContext().ensureActive()
            bitmap
        } catch (cancelled: CancellationException) {
            bitmap.recycle()
            throw cancelled
        }
    }

    private fun loadImageBlocking(
        uri: Uri,
        maxLongEdge: Int,
        maxPixels: Long
    ): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return loadImageWithImageDecoder(uri, maxLongEdge, maxPixels)
        }
        return loadImageWithBitmapFactory(uri, maxLongEdge, maxPixels)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun loadImageWithImageDecoder(
        uri: Uri,
        maxLongEdge: Int,
        maxPixels: Long
    ): Bitmap {
        val source = ImageDecoder.createSource(contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val dimensions = calculateViewerImageDimensions(
                info.size.width,
                info.size.height,
                maxLongEdge,
                maxPixels
            )
            decoder.setTargetSize(dimensions.first, dimensions.second)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setOnPartialImageListener { false }
        }
    }

    private fun loadImageWithBitmapFactory(
        uri: Uri,
        maxLongEdge: Int,
        maxPixels: Long
    ): Bitmap {
        val orientation = contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: throw FileNotFoundException("The image URI did not provide readable data.")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("The image dimensions are invalid.")
        }

        val sampleSize = calculateViewerImageSampleSize(
            bounds.outWidth,
            bounds.outHeight,
            maxLongEdge,
            maxPixels
        )
        val decoded = contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } ?: throw IllegalArgumentException("The image data could not be decoded.")

        var current = decoded
        return try {
            val target = calculateViewerImageDimensions(
                decoded.width,
                decoded.height,
                maxLongEdge,
                maxPixels
            )
            val resized = if (target.first != decoded.width || target.second != decoded.height) {
                Bitmap.createScaledBitmap(decoded, target.first, target.second, true)
            } else {
                decoded
            }
            if (resized !== decoded) decoded.recycle()
            current = resized

            val transform = viewerImageOrientation(orientation)
            if (transform.rotationDegrees == 0 && !transform.flipHorizontally) {
                resized
            } else {
                val matrix = Matrix().apply {
                    setRotate(transform.rotationDegrees.toFloat())
                    if (transform.flipHorizontally) postScale(-1f, 1f)
                }
                val oriented = Bitmap.createBitmap(
                    resized,
                    0,
                    0,
                    resized.width,
                    resized.height,
                    matrix,
                    true
                )
                if (oriented !== resized) resized.recycle()
                current = oriented
                oriented
            }
        } catch (error: Throwable) {
            if (!current.isRecycled) current.recycle()
            if (!decoded.isRecycled && decoded !== current) decoded.recycle()
            throw error
        }
    }

    suspend fun loadText(uri: Uri, maxCharacters: Int = MAX_TEXT_PREVIEW_CHARACTERS): BoundedTextPreview =
        withContext(Dispatchers.IO) {
            val stream: InputStream = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("The text file could not be opened.")
            stream.use { input ->
                InputStreamReader(input, Charsets.UTF_8).use { reader ->
                    readBoundedText(reader, maxCharacters)
                }
            }
        }

}

private fun sampledDimension(dimension: Int, sampleSize: Int): Int =
    ((dimension.toLong() + sampleSize - 1) / sampleSize).toInt()

private const val MAX_IMAGE_LONG_EDGE = 4096
private const val MAX_IMAGE_PIXELS = 8_000_000L
private const val MAX_TEXT_PREVIEW_CHARACTERS = 1_000_000
private const val TEXT_PREVIEW_INITIAL_CAPACITY = 16_384
private const val TEXT_PREVIEW_BUFFER_SIZE = 8_192
