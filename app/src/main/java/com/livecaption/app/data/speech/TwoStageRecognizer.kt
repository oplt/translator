package com.livecaption.app.data.speech

import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SpeechSegment

/** Uses the fast model for partials and the quality model for full final segments. */
class TwoStageRecognizer(
    private val fast: SpeechRecognizer,
    private val quality: SpeechRecognizer
) : SpeechRecognizer {
    private var language: Language? = null
    private var qualityPrepared = false

    override suspend fun prepare(language: Language) {
        fast.prepare(language)
        if (this.language != language) qualityPrepared = false
        this.language = language
    }

    override suspend fun recognize(segment: SpeechSegment) = if (!segment.isFinal) {
        fast.recognize(segment)
    } else {
        if (!qualityPrepared) {
            quality.prepare(checkNotNull(language) { "Recognizer not prepared" })
            qualityPrepared = true
        }
        quality.recognize(segment)
    }

    override fun supportedLanguages() = fast.supportedLanguages().intersect(quality.supportedLanguages().toSet()).toList()

    override suspend fun release() {
        try {
            quality.release()
        } finally {
            qualityPrepared = false
            language = null
            fast.release()
        }
    }
}
