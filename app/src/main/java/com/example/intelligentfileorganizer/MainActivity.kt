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
import com.example.intelligentfileorganizer.ui.theme.IntelligentFileOrganizerTheme

class MainActivity : ComponentActivity() {

    private var incomingFileUri by mutableStateOf<Uri?>(null)
    private var incomingFileName by mutableStateOf<String?>(null)
    private var incomingMimeType by mutableStateOf<String?>(null)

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
                        onIncomingUriConsumed = {
                            incomingFileUri = null
                            incomingFileName = null
                            incomingMimeType = null
                        }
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
        }
    }
}

