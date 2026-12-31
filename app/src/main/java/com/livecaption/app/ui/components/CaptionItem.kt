package com.livecaption.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.TranslationStatus

@Composable
fun CaptionItem(
    caption: Caption,
    fontSizeSp: Int,
    showOriginal: Boolean,
    isLatest: Boolean = false
) {
    val translation = caption.translatedText?.takeIf {
        caption.translationStatus == TranslationStatus.COMPLETED && it.isNotBlank()
    }
    val isSameLanguage = caption.sourceLanguage == caption.targetLanguage
    val secondaryFontSize = (fontSizeSp - 4).coerceAtLeast(12)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isLatest) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .heightIn(min = 24.dp)
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Keep the source in place as translation arrives underneath it.
            if (showOriginal || isSameLanguage || translation == null) {
                Text(
                    text = caption.originalText,
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.38f).sp,
                    fontWeight = if (isLatest) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!isSameLanguage && translation != null) {
                val translationFontSize = if (showOriginal) secondaryFontSize else fontSizeSp
                Text(
                    text = translation,
                    fontSize = translationFontSize.sp,
                    lineHeight = (translationFontSize * 1.35f).sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Status metadata for in-progress or failed lines
            val statusText = when {
                !caption.isFinal -> "Updating…"
                !isSameLanguage && caption.translationStatus == TranslationStatus.PENDING -> "Translating…"
                !isSameLanguage && caption.translationStatus == TranslationStatus.FAILED -> "Translation unavailable"
                else -> null
            }
            if (statusText != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (caption.translationStatus == TranslationStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}
