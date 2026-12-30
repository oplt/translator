package com.livecaption.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.model.UserSettings

@Composable
fun SettingsScreen(settings: UserSettings, error: String?, onUpdate: ((UserSettings) -> UserSettings) -> Unit, onBack: () -> Unit) {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onBack) { Text("Back") }
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            SettingSwitch("Show original text", settings.showOriginalText) { checked -> onUpdate { it.copy(showOriginalText = checked) } }
            SettingSwitch("Keep screen awake while listening", settings.keepScreenOn) { checked -> onUpdate { it.copy(keepScreenOn = checked) } }
            SettingSwitch("Translate partial captions", settings.translatePartials) { checked -> onUpdate { it.copy(translatePartials = checked) } }
            Text("Partial translation needs additional inference and may increase battery use and caption latency.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ onUpdate { it.copy(fontSizeSp = (it.fontSizeSp - 2).coerceAtLeast(10)) } }) { Text("Smaller") }
                Text("${settings.fontSizeSp} sp", Modifier.padding(top = 12.dp))
                OutlinedButton({ onUpdate { it.copy(fontSizeSp = (it.fontSizeSp + 2).coerceAtMost(32)) } }) { Text("Larger") }
            }
            Text("Caption history: ${settings.captionHistoryLimit}")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ onUpdate { it.copy(captionHistoryLimit = (it.captionHistoryLimit - 10).coerceAtLeast(10)) } }) { Text("Fewer") }
                OutlinedButton({ onUpdate { it.copy(captionHistoryLimit = (it.captionHistoryLimit + 10).coerceAtMost(500)) } }) { Text("More") }
            }
            Text("Audio is held only in bounded memory buffers. Captions disappear when the app process ends or you clear them. Only settings and downloaded models persist. No accounts, analytics, cloud inference, or telemetry SDKs.")
            Text("Whisper translates Dutch, Turkish and other supported speech into English. Other translation targets are unavailable.")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(end = 16.dp, top = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
