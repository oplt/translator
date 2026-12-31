package com.livecaption.app.domain.engine

/** Translates the displayed source caption locally. */
fun interface TextTranslationEngine {
    suspend fun translate(text: String): String

    suspend fun prepare() {}

    suspend fun release() {}
}
