package com.livecaption.app.ui.caption

import com.livecaption.app.domain.model.*
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycleState

data class CaptionUiState(
    val captions: List<Caption> = emptyList(),
    val sessionState: SessionState = SessionState.Idle,
    val sourceLanguage: Language = Language.DUTCH,
    val targetLanguage: Language = Language.ENGLISH,
    val audioLevel: Float = 0f,
    val modelsReady: Boolean = false,
    val settings: UserSettings = UserSettings.DEFAULT,
    val inputSource: GlassesInputSource = GlassesInputSource.PHONE,
    val processingDelayed: Boolean = false,
    val glassesConnection: GlassesLifecycleState = GlassesLifecycleState.Disconnected
)
