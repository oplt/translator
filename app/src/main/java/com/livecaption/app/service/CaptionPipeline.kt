package com.livecaption.app.service

import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.SpeechTranslationEngine
import com.livecaption.app.domain.model.*
import com.livecaption.app.domain.repository.CaptionRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** One capture collector, one inference worker, one translation worker per session. */
class CaptionPipeline(
    private val segmentSource: (String) -> Flow<SpeechSegment>,
    private val stopCapture: () -> Unit,
    private val recognizer: SpeechRecognizer,
    private val stabilizer: CaptionStabilizer,
    private val translator: SpeechTranslationEngine,
    private val captionRepository: CaptionRepository,
    private val settingsProvider: suspend () -> UserSettings,
    private val scope: CoroutineScope,
    private val resetCapture: () -> Unit = {}
) {
    private data class TranslationWork(val caption: Caption, val segment: SpeechSegment)

    private val lifecycleMutex = Mutex()
    private var pipelineJob: Job? = null

    suspend fun start() = lifecycleMutex.withLock {
        if (pipelineJob?.isActive == true) return@withLock
        captionRepository.setSessionState(SessionState.Preparing)
        pipelineJob = scope.launch { runSession() }
    }

    private suspend fun runSession() {
        val sessionId = UUID.randomUUID().toString()
        val recognition = CoalescingQueue<SpeechSegment>(AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY) { it.segmentId }
        val translations = CoalescingQueue<TranslationWork>(AppConfig.TRANSLATION_QUEUE_CAPACITY) { it.caption.segmentId }
        val latest = ConcurrentHashMap<String, Int>()
        stabilizer.clearAll()
        try {
            resetCapture()
            val settings = settingsProvider()
            recognizer.prepare(settings.sourceLanguage)
            require(settings.targetLanguage == Language.ENGLISH) { "Translation target must be English" }
            captionRepository.setSessionState(SessionState.Listening)
            coroutineScope {
                launch {
                    try {
                        segmentSource(sessionId).collect { segment ->
                            latest[segment.segmentId] = segment.revision
                            val accepted = recognition.offer(segment)
                            // Never silently lose a final or block the microphone behind inference.
                            check(accepted || !segment.isFinal) {
                                "Speech recognition cannot keep up. Stop and try shorter phrases."
                            }
                        }
                    } finally { recognition.close() }
                }
                launch {
                    try {
                        recognition.items.collect { segment ->
                            if (!segment.isFinal && latest[segment.segmentId] != segment.revision) return@collect
                            val result = recognizer.recognize(segment)
                            val caption = stabilizer.stabilize(result, settings.targetLanguage)
                            if (segment.isFinal) latest.remove(segment.segmentId)
                            if (caption != null) {
                                captionRepository.upsertCaption(caption)
                                if (caption.sourceLanguage != caption.targetLanguage &&
                                    (caption.isFinal || settings.translatePartials)) {
                                    val accepted = translations.offer(TranslationWork(caption, segment))
                                    if (!accepted && caption.isFinal) captionRepository.updateTranslation(
                                        caption.sessionId, caption.segmentId, caption.revision, "", TranslationStatus.FAILED
                                    )
                                }
                            }
                        }
                    } finally { translations.close() }
                }
                launch {
                    translations.items.collect { work -> translate(work) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = when (e) {
                is AudioRecorder.AudioCaptureException -> e.error
                else -> AppError.ResourceFailure("caption session", e.message ?: "Session failed")
            }
            captionRepository.setSessionState(SessionState.FatalError(error))
        } finally {
            withContext(NonCancellable) {
                try { recognizer.release() } catch (e: Exception) {
                    captionRepository.setSessionState(SessionState.FatalError(
                        AppError.ResourceFailure("speech model cleanup", e.message ?: "Cannot release speech model")
                    ))
                }
                recognition.cancel()
                translations.cancel()
                latest.clear()
                stabilizer.clearAll()
                captionRepository.setAudioLevel(0f)
            }
        }
    }

    private suspend fun translate(work: TranslationWork) {
        val caption = work.caption
        fun isCurrent() = captionRepository.captions.value.any {
            it.sessionId == caption.sessionId && it.segmentId == caption.segmentId &&
                it.revision == caption.revision
        }
        if (!caption.isFinal) delay(AppConfig.TRANSLATION_DEBOUNCE_MS.toLong())
        if (!isCurrent()) return
        captionRepository.updateTranslation(caption.sessionId, caption.segmentId, caption.revision,
            "", TranslationStatus.PENDING)
        try {
            val translated = translator.translate(work.segment, caption.sourceLanguage, caption.targetLanguage)
            if (isCurrent()) captionRepository.updateTranslation(
                caption.sessionId, caption.segmentId, caption.revision, translated, TranslationStatus.COMPLETED
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            captionRepository.updateTranslation(caption.sessionId, caption.segmentId, caption.revision,
                "", TranslationStatus.FAILED)
        }
    }

    suspend fun pause() = finish(SessionState.Paused)
    suspend fun resume() = start()
    suspend fun stop() = finish(SessionState.Idle)

    private suspend fun finish(state: SessionState) = lifecycleMutex.withLock {
        val preparing = captionRepository.sessionState.value == SessionState.Preparing
        captionRepository.setSessionState(SessionState.Stopping)
        stopCapture()
        val job = pipelineJob
        // Finish endpointing and queued finals on ordinary Stop/Pause, with a bounded drain.
        if (preparing) job?.cancelAndJoin()
        else if (withTimeoutOrNull(15_000) { job?.join(); true } == null) job?.cancelAndJoin()
        pipelineJob = null
        captionRepository.setAudioLevel(0f)
        captionRepository.setSessionState(state)
    }
}
