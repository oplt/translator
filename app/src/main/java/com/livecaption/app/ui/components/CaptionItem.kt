package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livecaption.app.domain.model.*

@Composable
fun CaptionItem(caption: Caption, fontSizeSp: Int, showOriginal: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showOriginal || caption.sourceLanguage == caption.targetLanguage) {
                Text(caption.originalText, fontSize = fontSizeSp.sp)
            }
            if (caption.sourceLanguage != caption.targetLanguage) {
                when (caption.translationStatus) {
                    TranslationStatus.COMPLETED -> Text(caption.translatedText.orEmpty(),
                        fontSize = fontSizeSp.sp, color = MaterialTheme.colorScheme.primary)
                    TranslationStatus.FAILED -> Text("Translation failed", color = MaterialTheme.colorScheme.error)
                    TranslationStatus.PENDING -> Text("Translating…", style = MaterialTheme.typography.labelMedium)
                    TranslationStatus.NOT_REQUESTED -> if (!showOriginal) Text(caption.originalText, fontSize = fontSizeSp.sp)
                }
            }
            if (!caption.isFinal) Text("Partial", style = MaterialTheme.typography.labelSmall)
        }
    }
}
