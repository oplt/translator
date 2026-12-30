package com.livecaption.app.ui.models

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livecaption.app.data.models.ModelManager

@Composable
fun ModelScreen(state: ModelUiState, sessionActive: Boolean, onDownload: (String) -> Unit,
    onDelete: (String) -> Unit, onCancel: () -> Unit, onBack: () -> Unit) {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onBack) { Text("Back") }
            Text("Speech models", style = MaterialTheme.typography.headlineMedium)
            Text("Downloads use the internet. Recognition and English translation run locally without SDK telemetry.")
            if (sessionActive) Text("Stop the caption session before changing models.")
            state.models.forEach { model ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(model.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("${model.files.sumOf { it.sizeBytes ?: 0 } / 1_000_000} MB · ${model.license} license")
                        if (model.id in state.installed) {
                            Text("Installed and verified")
                            OutlinedButton({ onDelete(model.id) }, enabled = !sessionActive && state.downloading == null) { Text("Delete") }
                        } else Button({ onDownload(model.id) }, enabled = !sessionActive && state.downloading == null) { Text("Download") }
                        if (state.downloading == model.id) {
                            when (val p = state.progress) {
                                is ModelManager.DownloadProgress.InProgress -> Text("${p.bytesDownloaded / 1_000_000} / ${(p.totalBytes ?: 0) / 1_000_000} MB")
                                ModelManager.DownloadProgress.Verifying -> Text("Verifying integrity…")
                                else -> Text("Connecting…")
                            }
                            TextButton(onCancel) { Text("Cancel download") }
                        }
                    }
                }
            }
            if (state.progress is ModelManager.DownloadProgress.Failed) Text(
                "Download failed: ${state.progress.error}", color = MaterialTheme.colorScheme.error)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
