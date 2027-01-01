package com.livecaption.app.data.speech

import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SpeechSegment

/** Owns a separate model so translation never holds the transcription model's mutex. */
class WhisperSpeechTranslator(
    private val recognizer: SherpaRecognizer,
    private val sourceLanguage: Language
) : TextTranslationEngine {
    override val requiresAudio = true
    override suspend fun prepare() = recognizer.prepare(sourceLanguage)
    override suspend fun translate(text: String): String = error("Whisper translation requires phrase audio")
    override suspend fun translate(text: String, segment: SpeechSegment): String {
        prepare()
        return recognizer.translate(text, segment)
    }
    override suspend fun release() = recognizer.release()
}
