package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.model.SessionState

@Composable
fun RecordingControls(state: SessionState, modelsReady: Boolean,
    onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            SessionState.Listening -> Button(onPause, Modifier.semantics { contentDescription = "Pause recording" }) { Text("Pause") }
            SessionState.Paused -> Button(onResume, Modifier.semantics { contentDescription = "Resume recording" }) { Text("Resume") }
            SessionState.Preparing, SessionState.Stopping -> Unit
            else -> Button(onStart, Modifier.semantics { contentDescription = "Start recording" }, enabled = modelsReady) { Text("Start") }
        }
        if (state == SessionState.Listening || state == SessionState.Paused || state == SessionState.Preparing) {
            Button(onStop, Modifier.semantics { contentDescription = "Stop recording" }) { Text("Stop") }
        }
    }
}
