package com.livecaption.app.data.speech

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One loaded Whisper model shared by serial transcription and speech translation. */
class SherpaRecognizer(
    private val encoderPath: String, private val decoderPath: String, private val tokensPath: String,
    private val metrics: SessionMetrics? = null,
    private val numThreads: Int = AppConfig.ASR_NUM_THREADS,
    private val tailPaddingFrames: Int = AppConfig.WHISPER_TAIL_PADDING_FRAMES
) : SpeechRecognizer, TextTranslationEngine {
    init { require(numThreads in 1..8) }

    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var preparedLanguage: Language? = null
    override val requiresAudio = true

    override suspend fun prepare(language: Language) = mutex.withLock {
        require(language in supportedLanguages()) { "Unsupported source language" }
        if (recognizer != null && preparedLanguage == language) return@withLock
        withContext(Dispatchers.Default) {
            releaseInternal()
            recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = AppConfig.SAMPLE_RATE_HZ, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(encoder = encoderPath, decoder = decoderPath,
                        language = language.bcp47Tag, task = "transcribe", tailPaddings = tailPaddingFrames),
                    tokens = tokensPath, numThreads = numThreads
                )
            ))
            preparedLanguage = language
        }
    }

    override suspend fun recognize(segment: SpeechSegment): RecognitionResult = mutex.withLock {
        val text = decode(segment)
        RecognitionResult(segment.sessionId, segment.segmentId, segment.revision, text,
            segment.startTimestampMs, segment.endTimestampMs, requireNotNull(preparedLanguage), segment.isFinal)
    }

    override suspend fun translate(text: String): String = error("Whisper translation requires phrase audio")

    override suspend fun translate(text: String, segment: SpeechSegment): String = mutex.withLock {
        decode(segment, task = "translate")
    }

    private suspend fun decode(segment: SpeechSegment, task: String = "transcribe"): String = withContext(Dispatchers.Default) {
        val rec = recognizer ?: throw RecognitionException(AppError.ModelUnavailable("whisper", "Not prepared"))
        require(segment.samples.size <= AppConfig.SAMPLE_RATE_HZ * AppConfig.MAX_SEGMENT_DURATION_MS / 1000)
        val config = rec.config
        rec.setConfig(config.copy(modelConfig = config.modelConfig.copy(
            whisper = config.modelConfig.whisper.copy(task = task)
        )))
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(FloatArray(segment.samples.size) { segment.samples[it] / 32768f }, AppConfig.SAMPLE_RATE_HZ)
            val started = metrics?.now() ?: 0L
            try {
                rec.decode(stream)
            } finally {
                val elapsed = metrics?.now() ?: 0L
                val kind = if (segment.isFinal) "final" else "partial"
                val prefix = if (task == "translate") "speech_translation" else "recognition_$kind"
                metrics?.elapsed("${prefix}_decode_ms", started, elapsed)
                if (started != 0L) metrics?.count("${prefix}_decoded_audio_ms", segment.durationMs)
            }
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
