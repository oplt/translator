package com.livecaption.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.model.Caption
import kotlinx.coroutines.launch

@Composable
fun CaptionList(
    captions: List<Caption>,
    fontSize: Int,
    showOriginal: Boolean,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var autoScrollEnabled by remember { mutableStateOf(true) }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount == 0 || lastVisible >= layoutInfo.totalItemsCount - 2
        }
    }

    // Pause auto-scroll when the user scrolls away from the bottom; resume when back at bottom.
    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress && !isAtBottom) {
            autoScrollEnabled = false
        } else if (isAtBottom && !listState.isScrollInProgress) {
            autoScrollEnabled = true
        }
    }

    val last = captions.lastOrNull()
    LaunchedEffect(last?.segmentId, last?.revision, captions.size) {
        if (captions.isNotEmpty() && autoScrollEnabled && !listState.isScrollInProgress) {
            listState.animateScrollToItem(captions.lastIndex)
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 4.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(
                items = captions,
                key = { _, item -> "${item.sessionId}:${item.segmentId}" }
            ) { index, caption ->
                CaptionItem(
                    caption = caption,
                    fontSizeSp = fontSize,
                    showOriginal = showOriginal,
                    isLatest = index == captions.lastIndex
                )
                if (index < captions.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = captions.isNotEmpty() && !autoScrollEnabled && !isAtBottom,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            FilledTonalButton(
                onClick = {
                    autoScrollEnabled = true
                    scope.launch {
                        if (captions.isNotEmpty()) {
                            listState.animateScrollToItem(captions.lastIndex)
                        }
                    }
                }
            ) {
                Text("Jump to latest ↓")
            }
        }
    }
}
