package com.livecaption.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun AudioIndicator(
    level: Float,
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    val target = if (active) level.coerceIn(0f, 1f) else 0f
    val animatedLevel by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 90),
        label = "audioLevel"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val fillColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(trackColor)
            .semantics { contentDescription = "Microphone level" }
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedLevel.coerceAtLeast(if (active) 0.04f else 0f))
                .clip(RoundedCornerShape(3.dp))
                .background(fillColor)
        )
    }
}
