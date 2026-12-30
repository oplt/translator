package com.livecaption.app.domain.engine

import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.RecognitionResult
import com.livecaption.app.domain.model.SpeechSegment

/**
 * Platform-independent speech recognition contract.
 * All methods are suspend; implementations must not block the main thread.
 */
interface SpeechRecognizer {

    /**
     * Prepare the recognizer for the given [language].
     * Loads models and allocates native resources.
     * Must be called before [recognize].
     */
    suspend fun prepare(language: Language)

    /**
     * Recognize a bounded speech segment.
     * Returns a [RecognitionResult] with the segment's identity and revision.
     * The caller is responsible for ensuring [segment] is within bounds.
     */
    suspend fun recognize(segment: SpeechSegment): RecognitionResult

    /** Languages supported by this recognizer instance. */
    fun supportedLanguages(): List<Language>

    /**
     * Explicit resource cleanup.
     * Releases native recognizer, streams, and model memory.
     * Safe to call multiple times.
     */
    suspend fun release()
}