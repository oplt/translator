package com.livecaption.app.ui.caption

import com.livecaption.app.domain.model.*

data class CaptionUiState(
    val captions: List<Caption> = emptyList(),
    val sessionState: SessionState = SessionState.Idle,
    val sourceLanguage: Language = Language.DUTCH,
    val targetLanguage: Language = Language.ENGLISH,
    val audioLevel: Float = 0f,
    val modelsReady: Boolean = false,
    val settings: UserSettings = UserSettings.DEFAULT
)
