package com.livecaption.app.data.speech

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.SpeechTranslationEngine
import com.livecaption.app.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One model allocation; transcription and English speech translation serialize native access. */
class SherpaRecognizer(
    private val encoderPath: String, private val decoderPath: String, private val tokensPath: String
) : SpeechRecognizer, SpeechTranslationEngine {
    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var preparedLanguage: Language? = null

    override suspend fun prepare(language: Language) = mutex.withLock {
        require(language in supportedLanguages()) { "Unsupported source language" }
        if (recognizer != null && preparedLanguage == language) return@withLock
        withContext(Dispatchers.Default) {
            releaseInternal()
            recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = AppConfig.SAMPLE_RATE_HZ, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(encoder = encoderPath, decoder = decoderPath,
                        language = language.bcp47Tag, task = "transcribe"),
                    tokens = tokensPath, numThreads = 2
                )
            ))
            preparedLanguage = language
        }
    }

    override suspend fun recognize(segment: SpeechSegment): RecognitionResult = mutex.withLock {
        val text = decode(segment, "transcribe")
        RecognitionResult(segment.sessionId, segment.segmentId, segment.revision, text,
            segment.startTimestampMs, segment.endTimestampMs, requireNotNull(preparedLanguage), segment.isFinal)
    }

    override suspend fun translate(segment: SpeechSegment, source: Language, target: Language): String = mutex.withLock {
        require(target == Language.ENGLISH) { "Whisper supports translation into English only" }
        require(source == preparedLanguage) { "Translation source does not match the active session" }
        decode(segment, "translate")
    }

    private suspend fun decode(segment: SpeechSegment, task: String): String = withContext(Dispatchers.Default) {
        val rec = recognizer ?: throw RecognitionException(AppError.ModelUnavailable("whisper", "Not prepared"))
        require(segment.samples.size <= AppConfig.SAMPLE_RATE_HZ * AppConfig.MAX_SEGMENT_DURATION_MS / 1000)
        val config = rec.config
        rec.setConfig(config.copy(modelConfig = config.modelConfig.copy(
            whisper = config.modelConfig.whisper.copy(task = task)
        )))
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(FloatArray(segment.samples.size) { segment.samples[it] / 32768f }, AppConfig.SAMPLE_RATE_HZ)
            rec.decode(stream)
            rec.getResult(stream).text.trim()
        } finally { stream.release() }
    }

    override fun supportedLanguages() = Language.ALL.filter { it.supportsAsr }
    override suspend fun release() = mutex.withLock { withContext(Dispatchers.Default) { releaseInternal() } }
    private fun releaseInternal() {
        recognizer?.release()
        recognizer = null
        preparedLanguage = null
    }
    class RecognitionException(val error: AppError) : Exception(error.toString())
}
