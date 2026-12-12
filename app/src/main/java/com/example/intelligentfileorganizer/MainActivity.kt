package com.example.intelligentfileorganizer

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.intelligentfileorganizer.navigation.AppNavigation
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import com.example.intelligentfileorganizer.ui.theme.IntelligentFileOrganizerTheme

class MainActivity : ComponentActivity() {

    private var incomingFileUri by mutableStateOf<Uri?>(null)
    private var incomingFileName by mutableStateOf<String?>(null)
    private var incomingMimeType by mutableStateOf<String?>(null)
    private var incomingIsShare by mutableStateOf(false)
    private var openHistoryRequest by mutableStateOf(false)
    private var openExistingFileIdRequest by mutableStateOf<Long?>(null)
    private var pendingDuplicateIdRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleIntent(intent)

        setContent {
            IntelligentFileOrganizerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNavigation(
                        incomingUri = incomingFileUri,
                        initialFileName = incomingFileName,
                        initialMimeType = incomingMimeType,
                        incomingIsShare = incomingIsShare,
                        onIncomingUriConsumed = {
                            incomingFileUri = null
                            incomingFileName = null
                            incomingMimeType = null
                            incomingIsShare = false
                        },
                        openHistoryRequest = openHistoryRequest,
                        onOpenHistoryConsumed = { openHistoryRequest = false },
                        openExistingFileIdRequest = openExistingFileIdRequest,
                        onOpenExistingFileIdConsumed = { openExistingFileIdRequest = null },
                        pendingDuplicateIdRequest = pendingDuplicateIdRequest,
                        onPendingDuplicateIdConsumed = { pendingDuplicateIdRequest = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        if (intent.getBooleanExtra(DownloadNotificationManager.EXTRA_OPEN_HISTORY, false)) {
            openHistoryRequest = true
            intent.removeExtra(DownloadNotificationManager.EXTRA_OPEN_HISTORY)
        }
        val fileId = intent.getLongExtra(DownloadNotificationManager.EXTRA_OPEN_FILE_ID, -1L)
        if (fileId > 0L) {
            openExistingFileIdRequest = fileId
            intent.removeExtra(DownloadNotificationManager.EXTRA_OPEN_FILE_ID)
        }
        intent.getStringExtra(DownloadNotificationManager.EXTRA_DUPLICATE_ID)?.let { dupId ->
            pendingDuplicateIdRequest = dupId
            intent.removeExtra(DownloadNotificationManager.EXTRA_DUPLICATE_ID)
        }

        var targetUri: Uri? = null
        when (intent.action) {
            Intent.ACTION_SEND -> {
                targetUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_VIEW -> {
                targetUri = intent.data
            }
        }

        if (targetUri != null) {
            try {
                // Try to take persistable URI permission if available
                contentResolver.takePersistableUriPermission(
                    targetUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}

            val metadata = (application as? FileOrganizerApp)?.container?.fileMetadataReader?.readMetadata(targetUri)
            incomingFileUri = targetUri
            incomingFileName = metadata?.displayName ?: (targetUri.lastPathSegment?.substringAfterLast('/') ?: "Document")
            incomingMimeType = metadata?.mimeType ?: intent.type ?: ""
            incomingIsShare = (intent.action == Intent.ACTION_SEND)
        }
    }
}
