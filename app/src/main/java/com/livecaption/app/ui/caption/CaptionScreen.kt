package com.livecaption.app.ui.caption

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.*
import com.livecaption.app.ui.components.*

@Composable
fun CaptionScreen(state: CaptionUiState, onStart: () -> Unit, onPause: () -> Unit,
    onResume: () -> Unit, onStop: () -> Unit, onClear: () -> Unit,
    onOpenSettings: () -> Unit, onOpenModels: () -> Unit,
    onChangeLanguages: (Language, Language) -> Unit) {
    val view = LocalView.current
    val active = state.sessionState == SessionState.Listening || state.sessionState == SessionState.Preparing ||
        state.sessionState == SessionState.Paused || state.sessionState == SessionState.Stopping
    DisposableEffect(view, state.settings.keepScreenOn, state.sessionState) {
        view.keepScreenOn = state.settings.keepScreenOn && state.sessionState == SessionState.Listening
        onDispose { view.keepScreenOn = false }
    }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("LiveCaption", style = MaterialTheme.typography.headlineSmall)
                TextButton(onOpenSettings, Modifier.semantics { contentDescription = "Settings" }) { Text("Settings") }
                TextButton(onOpenModels, Modifier.semantics { contentDescription = "Models" }) { Text("Models") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LanguageSelector(state.sourceLanguage, Language.ALL, !active) { onChangeLanguages(it, state.targetLanguage) }
                Text("→", Modifier.padding(top = 12.dp))
                LanguageSelector(state.targetLanguage, Language.ALL.filter { it.supportsTranslation }, !active) {
                    onChangeLanguages(state.sourceLanguage, it)
                }
            }
            Text("Offline speech translation into English. Audio and captions stay on this device.",
                style = MaterialTheme.typography.bodySmall)
            Text(sessionLabel(state.sessionState), color = if (state.sessionState is SessionState.FatalError)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (!state.modelsReady) Text("Download the speech models from Models before starting.")
            AudioIndicator(state.audioLevel, Modifier.fillMaxWidth())
            CaptionList(state.captions, state.settings.fontSizeSp, state.settings.showOriginalText, Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                RecordingControls(state.sessionState, state.modelsReady, onStart, onPause, onResume, onStop)
                TextButton(onClear) { Text("Clear") }
            }
        }
    }
}

private fun sessionLabel(state: SessionState): String = when (state) {
    SessionState.Idle -> "Ready"
    SessionState.Preparing -> "Loading speech model…"
    SessionState.Listening -> "Listening…"
    SessionState.Paused -> "Paused"
    SessionState.Stopping -> "Finishing captions…"
    is SessionState.FatalError -> errorLabel(state.error)
    is SessionState.RecoverableError -> errorLabel(state.error)
}

private fun errorLabel(error: AppError): String = when (error) {
    AppError.MicrophonePermissionDenied -> "Microphone permission denied. Enable it in Android app settings."
    is AppError.AudioCaptureFailure -> error.reason
    is AppError.ModelUnavailable -> error.reason
    is AppError.UnsupportedLanguage -> "Unsupported ${error.capability} language: ${error.languageTag}"
    is AppError.InferenceFailure -> error.reason
    is AppError.TranslationFailure -> error.reason
    is AppError.ResourceFailure -> error.reason
    is AppError.Recoverable -> error.reason
    is AppError.Fatal -> error.reason
}
