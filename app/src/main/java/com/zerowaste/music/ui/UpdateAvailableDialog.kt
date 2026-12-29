package com.zerowaste.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerowaste.music.data.update.UpdateDownloadState
import com.zerowaste.music.data.update.UpdateReleaseInfo

@Composable
fun UpdateAvailableDialog(
    currentVersion: String,
    release: UpdateReleaseInfo,
    downloadState: UpdateDownloadState?,
    onDownloadAndInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val downloading = downloadState as? UpdateDownloadState.Downloading
    val progress = downloading?.progress ?: 0f
    val error = (downloadState as? UpdateDownloadState.Error)?.message
    val ready = downloadState is UpdateDownloadState.Ready

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Update Available")
                Text(
                    release.tagName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Installed version: $currentVersion",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val notes = release.releaseNotes.trim().ifBlank { "No release notes provided." }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
                if (downloading != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Downloading… ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (ready) {
                    Text(
                        "Download complete. Tap Install to continue.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (error != null) {
                    Text(
                        error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDownloadAndInstall,
                enabled = downloading == null
            ) {
                Text(
                    when (downloadState) {
                        is UpdateDownloadState.Ready -> "Install"
                        is UpdateDownloadState.Error -> "Retry"
                        else -> "Download & Install"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Later")
            }
        }
    )
}
