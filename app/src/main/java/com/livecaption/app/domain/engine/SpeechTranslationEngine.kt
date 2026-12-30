package com.livecaption.app.domain.engine

import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SpeechSegment

/** Translates speech locally; supported target languages are explicit. */
interface SpeechTranslationEngine {
    suspend fun translate(segment: SpeechSegment, source: Language, target: Language): String
}
