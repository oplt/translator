package com.livecaption.app.domain.engine

import com.livecaption.app.domain.model.SpeechSegment

/** Local caption translation, optionally using the phrase's audio. */
fun interface TextTranslationEngine {
    suspend fun translate(text: String): String

    val requiresAudio: Boolean get() = false

    suspend fun translate(text: String, segment: SpeechSegment): String = translate(text)

    suspend fun prepare() {}

    suspend fun release() {}
}
