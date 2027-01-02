package com.livecaption.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Phonelink
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.ui.models.ModelUiState

@Composable
fun SettingsScreen(
    settings: UserSettings,
    error: String?,
    onUpdate: ((UserSettings) -> UserSettings) -> Unit,
    onBack: () -> Unit,
    modelState: ModelUiState = ModelUiState(),
    sessionActive: Boolean = false,
    onDownloadModel: (String) -> Unit = {},
    onDeleteModel: (String) -> Unit = {},
    onCancelDownload: () -> Unit = {}
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = onBack) { Text("← Back") }
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            error?.let {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 1. Captions
            SettingsSection("Captions", Icons.Filled.ClosedCaption) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "TRANSLATION_ONLY" to "Translation",
                        "ORIGINAL_ONLY" to "Original",
                        "ORIGINAL_AND_TRANSLATION" to "Both"
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = settings.glassesDisplayMode == value,
                            enabled = !sessionActive,
                            onClick = { onUpdate { it.copy(glassesDisplayMode = value) } },
                            label = { Text(label) }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingSwitch(
                    label = "Show original text",
                    subtitle = "Display recognized speech above the English translation",
                    checked = settings.showOriginalText,
                    onChange = { checked -> onUpdate { it.copy(showOriginalText = checked) } }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingSwitch(
                    label = "Darker caption surface",
                    subtitle = "Use a dark background for low-light use",
                    checked = settings.darkCaptionSurface,
                    onChange = { checked -> onUpdate { it.copy(darkCaptionSurface = checked) } }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "Text size",
                    valueText = "${settings.fontSizeSp} sp",
                    decreaseLabel = "A−",
                    increaseLabel = "A+",
                    canDecrease = settings.fontSizeSp > 10,
                    canIncrease = settings.fontSizeSp < 32,
                    onDecrease = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp - 2).coerceAtLeast(10)) } },
                    onIncrease = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp + 2).coerceAtMost(32)) } },
                    valueFontSizeSp = settings.fontSizeSp
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "History limit",
                    valueText = "${settings.captionHistoryLimit} lines",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.captionHistoryLimit > 10,
                    canIncrease = settings.captionHistoryLimit < 500,
                    onDecrease = {
                        onUpdate { it.copy(captionHistoryLimit = (it.captionHistoryLimit - 10).coerceAtLeast(10)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(captionHistoryLimit = (it.captionHistoryLimit + 10).coerceAtMost(500)) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "Lens characters",
                    valueText = "${settings.glassesMaxCharacters}",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.glassesMaxCharacters > 20,
                    canIncrease = settings.glassesMaxCharacters < 320,
                    onDecrease = {
                        onUpdate { it.copy(glassesMaxCharacters = (it.glassesMaxCharacters - 20).coerceAtLeast(20)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(glassesMaxCharacters = (it.glassesMaxCharacters + 20).coerceAtMost(320)) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "Lens lines",
                    valueText = "${settings.glassesMaxLines}",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.glassesMaxLines > 1,
                    canIncrease = settings.glassesMaxLines < 8,
                    onDecrease = {
                        onUpdate { it.copy(glassesMaxLines = (it.glassesMaxLines - 1).coerceAtLeast(1)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(glassesMaxLines = (it.glassesMaxLines + 1).coerceAtMost(8)) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "Lens update interval",
                    valueText = "${settings.glassesUpdateIntervalMs} ms",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.glassesUpdateIntervalMs > 40,
                    canIncrease = settings.glassesUpdateIntervalMs < 1_000,
                    onDecrease = {
                        onUpdate { it.copy(glassesUpdateIntervalMs = (it.glassesUpdateIntervalMs - 40).coerceAtLeast(40)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(glassesUpdateIntervalMs = (it.glassesUpdateIntervalMs + 40).coerceAtMost(1_000)) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                StepperRow(
                    label = "Final caption reading time",
                    valueText = "${settings.glassesFinalHoldMs} ms",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.glassesFinalHoldMs > 0,
                    canIncrease = settings.glassesFinalHoldMs < 5_000,
                    onDecrease = {
                        onUpdate { it.copy(glassesFinalHoldMs = (it.glassesFinalHoldMs - 200).coerceAtLeast(0)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(glassesFinalHoldMs = (it.glassesFinalHoldMs + 200).coerceAtMost(5_000)) }
                    }
                )
            }

            // 2. Performance
            SettingsSection("Performance", Icons.Filled.Speed) {
                SettingSwitch(
                    label = "Translate partial captions",
                    subtitle = "Translates speech before a sentence finishes. Uses more battery and may increase latency.",
                    checked = settings.translatePartials,
                    onChange = { checked -> onUpdate { it.copy(translatePartials = checked) } }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SettingSwitch(
                    label = "Noisy environment mode",
                    subtitle = "Raises speech detection threshold and enables hardware noise suppression when available.",
                    checked = settings.noisyEnvironment,
                    onChange = { checked -> onUpdate { it.copy(noisyEnvironment = checked) } }
                )
                StepperRow(
                    label = "Recognition threads",
                    valueText = if (settings.asrThreadsOverride == 0) "Auto" else "${settings.asrThreadsOverride}",
                    decreaseLabel = "−",
                    increaseLabel = "+",
                    canDecrease = settings.asrThreadsOverride > 0,
                    canIncrease = settings.asrThreadsOverride < 4,
                    onDecrease = {
                        onUpdate { it.copy(asrThreadsOverride = (it.asrThreadsOverride - 1).coerceAtLeast(0)) }
                    },
                    onIncrease = {
                        onUpdate { it.copy(asrThreadsOverride = (it.asrThreadsOverride + 1).coerceAtMost(4)) }
                    }
                )
            }

            // 3. Screen
            SettingsSection("Screen", Icons.Filled.Phonelink) {
                SettingSwitch(
                    label = "Keep screen awake while listening",
                    subtitle = "Prevents the display from sleeping during active sessions",
                    checked = settings.keepScreenOn,
                    onChange = { checked -> onUpdate { it.copy(keepScreenOn = checked) } }
                )
            }

            // 4. Offline models
            SettingsSection("Offline models", Icons.Filled.Download) {
                SettingSwitch(
                    label = "Prefer higher caption accuracy",
                    subtitle = "Use a faster model for live text and the best installed model for final captions when possible.",
                    checked = settings.preferQualityModel,
                    enabled = !sessionActive,
                    onChange = { checked -> onUpdate { it.copy(preferQualityModel = checked) } }
                )
                val visibleModels = modelState.models.filter {
                    it.type != "translation" || it.isNeededFor(settings.sourceLanguage)
                }
                visibleModels.forEach { model ->
                    ModelSettingsRow(
                        model = model,
                        installed = model.id in modelState.installed,
                        downloading = modelState.downloading == model.id,
                        enabled = !sessionActive && modelState.downloading == null,
                        onInstall = { onDownloadModel(model.id) },
                        onDelete = { onDeleteModel(model.id) },
                        onCancel = onCancelDownload
                    )
                }

                val downloadError =
                    (modelState.progress as? ModelManager.DownloadProgress.Failed)?.error
                if (downloadError != null) {
                    Text(
                        text = "Download failed: $downloadError",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                modelState.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ModelSettingsRow(
    model: ModelManager.ModelSpec,
    installed: Boolean,
    downloading: Boolean,
    enabled: Boolean,
    onInstall: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit
) {
    val sizeMb = model.files.sumOf { it.sizeBytes ?: 0L } / 1_000_000L
    val modelLabel = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(model.displayName)
        }
        withStyle(
            SpanStyle(
                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) {
            append(" - $sizeMb MB")
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = modelLabel,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )

        if (downloading) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = "Cancel installing ${model.displayName}" }
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
            }
        } else {
            val actionLabel = if (installed) {
                "Delete ${model.displayName}"
            } else {
                "Install ${model.displayName}"
            }
            IconButton(
                onClick = if (installed) onDelete else onInstall,
                enabled = enabled,
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = actionLabel }
            ) {
                Icon(
                    imageVector = if (installed) Icons.Filled.Delete else Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    decreaseLabel: String,
    increaseLabel: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    valueFontSizeSp: Int? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            if (valueFontSizeSp == null) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDecrease,
                enabled = canDecrease,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 40.dp)
            ) {
                Text(decreaseLabel)
            }
            if (valueFontSizeSp != null) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = valueFontSizeSp.sp,
                        lineHeight = (valueFontSizeSp * 1.2f).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(min = 44.dp)
                        .semantics { contentDescription = "Caption font size $valueText" },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
            OutlinedButton(
                onClick = onIncrease,
                enabled = canIncrease,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 40.dp)
            ) {
                Text(increaseLabel)
            }
        }
    }
}
