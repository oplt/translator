package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.SessionState

@Composable
fun RecordingControls(
    state: SessionState,
    modelsReady: Boolean,
    hasCaptions: Boolean = false,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onOpenModels: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRequestClear: () -> Unit = {}
) {
    val buttonModifier = Modifier.heightIn(min = 52.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!modelsReady) {
            Button(
                onClick = onOpenModels,
                modifier = buttonModifier.weight(1f)
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Set up offline models")
            }
            return@Row
        }

        when (state) {
            SessionState.Listening -> {
                FilledIconButton(
                    onClick = onPause,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics { contentDescription = "Pause recording" }
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(24.dp))
                }
                OutlinedIconButton(
                    onClick = onStop,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics { contentDescription = "Stop recording" }
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }

            SessionState.Paused -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onRequestClear,
                        enabled = hasCaptions,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics { contentDescription = "Clear captions and translation" }
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                    FilledIconButton(
                        onClick = onResume,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics { contentDescription = "Resume recording" }
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                    OutlinedIconButton(
                        onClick = onStop,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics { contentDescription = "Stop recording" }
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
            }

            SessionState.Preparing -> {
                FilledTonalButton(
                    onClick = {},
                    enabled = false,
                    modifier = buttonModifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Loading speech model…")
                }
                OutlinedIconButton(
                    onClick = onStop,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics { contentDescription = "Stop recording" }
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }

            SessionState.Stopping -> {
                FilledTonalButton(
                    onClick = {},
                    enabled = false,
                    modifier = buttonModifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Finishing captions…")
                }
            }

            is SessionState.FatalError, is SessionState.RecoverableError -> {
                val error = (state as? SessionState.FatalError)?.error
                    ?: (state as SessionState.RecoverableError).error
                when (error) {
                    AppError.MicrophonePermissionDenied -> {
                        Button(
                            onClick = onOpenAppSettings,
                            modifier = buttonModifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open app settings")
                        }
                        OutlinedButton(
                            onClick = onStart,
                            modifier = buttonModifier.semantics { contentDescription = "Start recording" }
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Try again")
                        }
                    }
                    is AppError.ModelUnavailable -> {
                        Button(
                            onClick = onOpenModels,
                            modifier = buttonModifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Set up offline models")
                        }
                    }
                    else -> {
                        Button(
                            onClick = onStart,
                            modifier = buttonModifier
                                .weight(1f)
                                .semantics { contentDescription = "Start recording" }
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Try again")
                        }
                    }
                }
            }

            SessionState.Idle -> {
                Box(modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        onClick = onRequestClear,
                        enabled = hasCaptions,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(52.dp)
                            .semantics { contentDescription = "Clear captions and translation" }
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                    FilledIconButton(
                        onClick = onStart,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(52.dp)
                            .semantics { contentDescription = "Start recording" }
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}
