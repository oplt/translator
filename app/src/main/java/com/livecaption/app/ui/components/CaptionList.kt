package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import com.livecaption.app.domain.model.Caption

/** Fixed space for the active caption so history never shifts as the text wraps or grows. */
private val CurrentCaptionHeight = 180.dp

@Composable
fun CaptionList(
    captions: List<Caption>,
    fontSize: Int,
    showOriginal: Boolean,
    modifier: Modifier = Modifier
) {
    val current = captions.lastOrNull()
    val history = remember(captions) { captions.dropLast(1).asReversed() }
    val historyHeadKey = history.firstOrNull()?.let { "${it.sessionId}:${it.segmentId}" }
    val currentScroll = rememberScrollState()
    val historyScroll = rememberLazyListState()

    // New history entries are inserted at index 0; keep the list anchored to the top
    // so older captions visibly move down instead of staying fixed in place.
    LaunchedEffect(historyHeadKey) {
        if (historyHeadKey != null) {
            historyScroll.scrollToItem(0)
        }
    }

    LaunchedEffect(
        current?.segmentId,
        current?.revision,
        current?.originalText,
        current?.translatedText,
        current?.translationStatus
    ) {
        if (current != null) {
            // Measure the updated text before keeping the newest lines visible.
            withFrameNanos { }
            currentScroll.scrollTo(currentScroll.maxValue)
        }
    }

    Column(modifier = modifier) {
        if (current != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CurrentCaptionHeight)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(currentScroll)
                ) {
                    CaptionItem(
                        caption = current,
                        fontSizeSp = fontSize,
                        showOriginal = showOriginal,
                        isLatest = true
                    )
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )
        }

        if (history.isNotEmpty()) {
            LazyColumn(
                state = historyScroll,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(
                    items = history,
                    key = { _, item -> "${item.sessionId}:${item.segmentId}" }
                ) { index, caption ->
                    CaptionItem(
                        caption = caption,
                        fontSizeSp = fontSize,
                        showOriginal = showOriginal,
                        isLatest = false
                    )
                    if (index < history.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        } else {
            // Preserve the caller's height when there is only a current caption.
            Box(modifier = Modifier.weight(1f))
        }
    }
}
