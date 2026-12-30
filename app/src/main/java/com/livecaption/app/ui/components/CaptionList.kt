package com.livecaption.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livecaption.app.domain.model.Caption

@Composable
fun CaptionList(captions: List<Caption>, fontSize: Int, showOriginal: Boolean, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val last = captions.lastOrNull()
    LaunchedEffect(last?.segmentId, last?.revision) {
        if (captions.isNotEmpty() && !listState.isScrollInProgress) listState.animateScrollToItem(captions.lastIndex)
    }
    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(captions, key = { "${it.sessionId}:${it.segmentId}" }) { CaptionItem(it, fontSize, showOriginal) }
    }
}
