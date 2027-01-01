package com.livecaption.app.ui.caption

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycleState
import com.livecaption.app.ui.components.AudioIndicator
import com.livecaption.app.ui.components.CaptionList
import com.livecaption.app.ui.components.LanguageSelector
import com.livecaption.app.ui.components.RecordingControls

@Composable
fun CaptionScreen(
    state: CaptionUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenGlasses: () -> Unit = {},
    onChangeLanguages: (Language, Language) -> Unit,
    onChangeFontSize: (Int) -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    simulatorDisplayText: String? = null
) {
    val view = LocalView.current
    val active = state.sessionState == SessionState.Listening ||
        state.sessionState == SessionState.Preparing ||
        state.sessionState == SessionState.Paused ||
        state.sessionState == SessionState.Stopping

    var showClearDialog by remember { mutableStateOf(false) }

    DisposableEffect(view, state.settings.keepScreenOn, state.sessionState) {
        view.keepScreenOn = state.settings.keepScreenOn && state.sessionState == SessionState.Listening
        onDispose { view.keepScreenOn = false }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear captions?") },
            text = {
                Text("Captions are kept only in memory for this session and cannot be recovered once cleared.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClear()
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        bottomBar = {
            Surface(
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    RecordingControls(
                        state = state.sessionState,
                        modelsReady = state.modelsReady,
                        hasCaptions = state.captions.isNotEmpty(),
                        onStart = onStart,
                        onPause = onPause,
                        onResume = onResume,
                        onStop = onStop,
                        onOpenModels = onOpenModels,
                        onOpenAppSettings = onOpenAppSettings,
                        onRequestClear = { showClearDialog = true }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Compact header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "LiveCaption",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onOpenGlasses) {
                        Text("Glasses")
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semantics { contentDescription = "Settings" }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 2. Language and session status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageSelector(
                        language = state.sourceLanguage,
                        choices = Language.ALL,
                        enabled = !active,
                        recentTags = state.settings.recentSourceLanguages,
                        onSelect = { onChangeLanguages(it, Language.ENGLISH) }
                    )
                    if (state.sourceLanguage == Language.ENGLISH) {
                        Text(
                            text = "English captions",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "→",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "English",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Quick A- / A+ font size control
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = { onChangeFontSize(-2) },
                        enabled = state.settings.fontSizeSp > 10,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .semantics { contentDescription = "Decrease caption size" }
                    ) {
                        Text("A−", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        text = "${state.settings.fontSizeSp}sp",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = state.settings.fontSizeSp.sp,
                            lineHeight = (state.settings.fontSizeSp * 1.2f).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .widthIn(min = 36.dp)
                            .semantics { contentDescription = "Caption font size ${state.settings.fontSizeSp}sp" },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false
                    )
                    OutlinedButton(
                        onClick = { onChangeFontSize(2) },
                        enabled = state.settings.fontSizeSp < 32,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .semantics { contentDescription = "Increase caption size" }
                    ) {
                        Text("A+", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            SessionStatusBar(
                sessionState = state.sessionState,
                modelsReady = state.modelsReady,
                audioLevel = state.audioLevel,
                inputSource = state.inputSource,
                processingDelayed = state.processingDelayed,
                glassesConnection = state.glassesConnection
            )

            if (simulatorDisplayText != null) {
                Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = RoundedCornerShape(8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text("Simulated glasses", color = MaterialTheme.colorScheme.inverseOnSurface,
                            style = MaterialTheme.typography.labelSmall)
                        Text(simulatorDisplayText.ifEmpty { "Waiting for captions" },
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // 3. Caption area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !state.modelsReady && state.captions.isEmpty() -> {
                        FirstRunEmptyState(onOpenModels = onOpenModels)
                    }
                    state.captions.isEmpty() && state.sessionState == SessionState.Idle -> {
                        ReadyEmptyState(sourceLanguage = state.sourceLanguage)
                    }
                    else -> {
                        CaptionList(
                            captions = state.captions,
                            fontSize = state.settings.fontSizeSp,
                            showOriginal = state.settings.showOriginalText,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionStatusBar(
    sessionState: SessionState,
    modelsReady: Boolean,
    audioLevel: Float,
    inputSource: GlassesInputSource,
    processingDelayed: Boolean,
    glassesConnection: GlassesLifecycleState
) {
    val isError = sessionState is SessionState.FatalError || sessionState is SessionState.RecoverableError
    if (isError) {
        val error = (sessionState as? SessionState.FatalError)?.error
            ?: (sessionState as SessionState.RecoverableError).error
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = errorLabel(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        return
    }

    val (statusColor, statusText) = when (sessionState) {
        SessionState.Listening ->
            if (processingDelayed) MaterialTheme.colorScheme.tertiary to "Processing delayed"
            else MaterialTheme.colorScheme.primary to "Listening"
        SessionState.Paused -> MaterialTheme.colorScheme.secondary to "Microphone paused"
        SessionState.Preparing -> MaterialTheme.colorScheme.primary to "Loading speech model…"
        SessionState.Stopping -> MaterialTheme.colorScheme.secondary to "Finishing captions…"
        SessionState.Idle -> if (inputSource == GlassesInputSource.GLASSES &&
            glassesConnection != GlassesLifecycleState.Connected
        ) {
            MaterialTheme.colorScheme.tertiary to
                if (glassesConnection == GlassesLifecycleState.Connecting) "Connecting glasses…"
                else "Glasses disconnected"
        } else if (modelsReady) {
            MaterialTheme.colorScheme.primary to "Ready"
        } else {
            MaterialTheme.colorScheme.outline to "Offline models required"
        }
        is SessionState.FatalError, is SessionState.RecoverableError ->
            MaterialTheme.colorScheme.error to ""
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusIcon(sessionState = sessionState, tint = statusColor)
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = " · " + if (inputSource == GlassesInputSource.GLASSES)
                    "Smart glasses"
                else "Phone",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (sessionState == SessionState.Listening) {
            AudioIndicator(
                level = audioLevel,
                active = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** State icon next to the status label so state is conveyed by icon and text, not color alone. */
@Composable
private fun StatusIcon(sessionState: SessionState, tint: androidx.compose.ui.graphics.Color) {
    when (sessionState) {
        SessionState.Listening -> Icon(
            imageVector = Icons.Filled.Mic,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        SessionState.Paused -> Icon(
            imageVector = Icons.Filled.Pause,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        SessionState.Preparing, SessionState.Stopping -> CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = tint
        )
        SessionState.Idle -> Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(tint)
        )
        is SessionState.FatalError, is SessionState.RecoverableError -> Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(tint)
        )
    }
}

@Composable
private fun FirstRunEmptyState(onOpenModels: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Welcome to LiveCaption",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Live captions and English translation, processed on your device.",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = "Three quick steps to get started:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SetupStep(number = 1, text = "Download the offline models (one-time)")
                SetupStep(number = 2, text = "Allow microphone access")
                SetupStep(number = 3, text = "Start listening and read live captions")
                Button(
                    onClick = onOpenModels,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Set up offline models")
                }
            }
        }
    }
}

@Composable
private fun SetupStep(number: Int, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "$number",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ReadyEmptyState(sourceLanguage: Language) {
    val direction = if (sourceLanguage == Language.ENGLISH) {
        "English captions"
    } else {
        "${sourceLanguage.displayName} → English"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = direction,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tap the microphone button below to caption speech on your device.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Audio and captions stay in memory on this phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun errorLabel(error: AppError): String = when (error) {
    AppError.MicrophonePermissionDenied ->
        "Microphone permission is required for live captions. Open app settings to allow microphone access."
    is AppError.AudioCaptureFailure -> error.reason
    is AppError.ModelUnavailable -> error.reason
    is AppError.UnsupportedLanguage -> "Unsupported ${error.capability} language: ${error.languageTag}"
    is AppError.InferenceFailure -> error.reason
    is AppError.TranslationFailure -> error.reason
    is AppError.ResourceFailure -> error.reason
    is AppError.Recoverable -> error.reason
    is AppError.Fatal -> error.reason
}
