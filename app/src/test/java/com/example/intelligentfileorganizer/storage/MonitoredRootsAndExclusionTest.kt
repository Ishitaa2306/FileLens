package com.example.intelligentfileorganizer.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MonitoredRootsAndExclusionTest {

    @Test
    fun testMonitoredRootsIncludeDownloadsAndWhatsApp() {
        val base = File("/storage/emulated/0")
        val downloads = File(base, "Download")
        val roots = DownloadAccessManager.getMonitoredRoots(externalStorageDir = base, downloadsDir = downloads)
        assertTrue("Monitored roots must not be empty", roots.isNotEmpty())
        
        val paths = roots.map { it.path.replace('\\', '/') }
        assertTrue("Must include downloads path", paths.any { it.endsWith("/Download") })
        assertTrue("Must include standard WhatsApp Documents path", paths.any { it.contains("com.whatsapp/WhatsApp/Media/WhatsApp Documents") })
        assertTrue("Must include WhatsApp Business Documents path", paths.any { it.contains("com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Documents") })
        assertTrue("Must include legacy WhatsApp Documents path", paths.any { it.contains("WhatsApp/Media/WhatsApp Documents") })
    }

    @Test
    fun testExclusionOfSentDirectoriesAndFiles() {
        val sentDir = File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/Sent")
        assertTrue("Sent directory must be excluded", DownloadAccessManager.isExcludedDirectory(sentDir))

        val sentFile = File(sentDir, "invoice.pdf")
        assertTrue("File inside Sent directory must be excluded", DownloadAccessManager.isExcludedFile(sentFile))

        val normalDoc = File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/invoice.pdf")
        assertFalse("Normal received doc must not be excluded", DownloadAccessManager.isExcludedFile(normalDoc))
        assertFalse("Normal WhatsApp documents dir must not be excluded", DownloadAccessManager.isExcludedDirectory(normalDoc.parentFile!!))
    }

    @Test
    fun testExclusionOfHiddenAndTemporaryFiles() {
        val hiddenDir = File("/storage/emulated/0/Download/.hidden")
        assertTrue("Hidden directory must be excluded", DownloadAccessManager.isExcludedDirectory(hiddenDir))

        val tempFile = File("/storage/emulated/0/Download/document.pdf.tmp")
        assertTrue("Temp file (.tmp) must be excluded", DownloadAccessManager.isExcludedFile(tempFile))

        val crDownloadFile = File("/storage/emulated/0/Download/document.pdf.crdownload")
        assertTrue("Incomplete Chrome download must be excluded", DownloadAccessManager.isExcludedFile(crDownloadFile))

        val dotFile = File("/storage/emulated/0/Download/.document.pdf")
        assertTrue("Dot file must be excluded", DownloadAccessManager.isExcludedFile(dotFile))
    }
}
