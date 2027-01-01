package com.livecaption.app.ui.glasses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycleState
import com.livecaption.app.domain.glasses.GlassesLifecycleUiState

@Composable
fun GlassesScreen(
    state: GlassesLifecycleUiState,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectPhone: () -> Unit,
    onSelectGlasses: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = onBack) { Text("← Back") }
                Text(
                    text = "Smart glasses",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = when (state.connection) {
                            GlassesLifecycleState.Connected -> "Connected"
                            GlassesLifecycleState.Connecting -> "Connecting"
                            GlassesLifecycleState.Error -> "Needs attention"
                            GlassesLifecycleState.Disconnected -> "Disconnected"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(state.status, style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Text(
                        "Microphone: " + if (state.microphoneAvailable) "available" else "unavailable"
                    )
                    Text(
                        "Display: " + if (state.displayAvailable) "available" else "unavailable"
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    SourceRow(
                        title = "Phone",
                        subtitle = "Use this phone's microphone",
                        selected = state.inputSource == GlassesInputSource.PHONE,
                        enabled = !state.sessionActive,
                        onSelect = onSelectPhone
                    )
                    HorizontalDivider()
                    SourceRow(
                        title = "Smart glasses",
                        subtitle = "Use glasses microphone when connected",
                        selected = state.inputSource == GlassesInputSource.GLASSES,
                        enabled = !state.sessionActive &&
                            state.connection == GlassesLifecycleState.Connected &&
                            state.microphoneAvailable,
                        onSelect = onSelectGlasses
                    )
                }
            }

            if (state.connection == GlassesLifecycleState.Connected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = !state.sessionActive,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disconnect")
                }
            } else {
                Text(
                    "The simulator uses the emulator camera when connecting, including for microphone-only sessions.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = onRequestPermissions,
                    enabled = !state.sessionActive && state.connection != GlassesLifecycleState.Connecting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Connect")
                }
            }

            if (state.sessionActive) {
                Text(
                    text = "Stop caption capture before changing devices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SourceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelect,
            enabled = enabled
        )
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
