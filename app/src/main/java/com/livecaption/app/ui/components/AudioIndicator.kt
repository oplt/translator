package com.livecaption.app.ui.components

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
fun AudioIndicator(level: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(progress = { level.coerceIn(0f, 1f) },
        modifier = modifier.semantics { contentDescription = "Microphone level" })
}
