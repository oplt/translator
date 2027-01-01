package com.livecaption.app.service

import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.*
import com.livecaption.app.domain.repository.CaptionRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.livecaption.app.metrics.SessionMetrics
import java.util.UUID
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.glasses.GlassesInputSource

/** One capture collector, one inference worker, one translation worker per session. */
class CaptionPipeline(
    private val segmentSource: (String) -> Flow<SpeechSegment>,
    private val stopCapture: suspend () -> Unit,
    private val recognizer: SpeechRecognizer,
    private val stabilizer: CaptionStabilizer,
    private val translator: TextTranslationEngine,
    private val captionRepository: CaptionRepository,
    private val settingsProvider: suspend () -> UserSettings,
    private val scope: CoroutineScope,
    private val resetCapture: suspend () -> Unit = {},
    private val cleanupCapture: suspend () -> Unit = {},
    private val glassesPolicy: GlassesDisplayPolicy = GlassesDisplayPolicy(),
    private val metrics: SessionMetrics? = null,
    private val modelVerificationMs: Long? = null,
    private val partialPacer: PartialDecodePacer = PartialDecodePacer(),
    private val onRecognizedText: (String, String) -> Unit = { _, _ -> }
) {
    private val lifecycleMutex = Mutex()
    private var pipelineJob: Job? = null
    private var cleanupOnFinalize = true
    private var glassesPresenter: GlassesCaptionPresenter? = null
    @Volatile private var latestRecognitionMs = 0L
    @Volatile private var latestQueueAgeMs = 0L

    suspend fun start() = lifecycleMutex.withLock {
        if (pipelineJob?.isActive == true) return@withLock
        cleanupOnFinalize = true
        latestQueueAgeMs = 0L
        latestRecognitionMs = 0L
        AppContainer.setProcessingDelayed(false)
        captionRepository.setSessionState(SessionState.Preparing)
        pipelineJob = scope.launch { runSession() }
    }

    private suspend fun runSession() {
        val sessionId = UUID.randomUUID().toString()
        val glassesDisplay = AppContainer.glassesDisplay
        if (glassesDisplay != null) {
            glassesPresenter = GlassesCaptionPresenter(
                captionRepository,
                glassesDisplay,
                scope,
                glassesPolicy,
                metrics,
                onDisplayFailure = AppContainer.glassesLifecycle::reportDisplayFailure,
                onDisplayRecovered = AppContainer.glassesLifecycle::reportDisplayRecovered
            )
            glassesPresenter?.beginSession(sessionId)
            glassesPresenter?.start()
        }
        metrics?.start()
        metrics?.count(
            if (AppContainer.glassesLifecycle.state.value.inputSource == GlassesInputSource.GLASSES)
                "session_glasses_input" else "session_phone_input"
        )
        val started = metrics?.now() ?: 0L
        modelVerificationMs?.let { metrics?.sample("model_verification_ms", it) }
        val recognition = CoalescingQueue<SpeechSegment>(
            AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY, metrics, "recognition",
            isPartial = { !it.isFinal },
            prioritizeFinals = true,
            maxBytes = AppConfig.RECOGNITION_QUEUE_MAX_BYTES,
            bytesOf = { it.samples.size * AppConfig.BYTES_PER_SAMPLE },
            onDequeued = { ageNanos ->
                partialPacer.dequeued(ageNanos)
                latestQueueAgeMs = ageNanos / 1_000_000L
                metrics?.sample("recognition_queue_age_ms", latestQueueAgeMs)
                AppContainer.setProcessingDelayed(
                    ProcessingDelayState.isDelayed(latestQueueAgeMs, 0)
                )
            }
        ) { it.segmentId }
        var overloaded = false
        var rejectedFinal = false
        var captureFailure: Exception? = null
        stabilizer.clearAll()
        try {
            partialPacer.reset()
            partialPacer.trackFinalBacklog(recognition::hasPendingFinals)
            resetCapture()
            val settings = settingsProvider()
            val prepareStart = metrics?.now() ?: 0L
            recognizer.prepare(settings.sourceLanguage)
            metrics?.elapsed("asr_model_load_ms", prepareStart)
            require(settings.targetLanguage == Language.ENGLISH) { "Translation target must be English" }
            captionRepository.setSessionState(SessionState.Listening)
            coroutineScope {
                val translations = CaptionTranslation(translator, captionRepository, metrics, this)
                launch {
                    try {
                        segmentSource(sessionId).collect { segment ->
                            if (!segment.isFinal && (overloaded || recognition.hasPendingFinals() ||
                                    partialPacer.intervalForSnapshot() == null)) {
                                metrics?.count("recognition_partial_skipped")
                                return@collect
                            }
                            if (segment.isFinal) {
                                if (segment.forcedCut) metrics?.count("vad_forced_cuts")
                                translations.supersedePartial()
                            }
                            val accepted = recognition.offer(segment)
                            if (segment.isFinal) {
                                if (!accepted) rejectedFinal = true
                                if (!overloaded && (!accepted || recognition.finalBacklogAtLimit(
                                        AppConfig.RECOGNITION_DRAIN_RESERVE_ITEMS, AppConfig.RECOGNITION_DRAIN_RESERVE_BYTES
                                    ))
                                ) {
                                    overloaded = true
                                    metrics?.count("recognition_overload_stops")
                                    captionRepository.setSessionState(SessionState.Stopping)
                                    requestStopCapture()
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        captureFailure = e
                        requestStopCapture()
                    } finally { recognition.close() }
                }
                launch {
                    var lastPublishedSegment: String? = null
                    try {
                        recognition.items.collect { segment ->
                            if (obsoletePartial(segment, recognition)) return@collect
                            val result = recognize(segment, recognition::hasPendingItems)
                            // Publish completed work even when a newer snapshot is waiting.
                            if (segment.isFinal) metrics?.count("final_segments_decoded")
                            val caption = stabilizer.stabilize(result, settings.targetLanguage)?.copy(
                                speechStartedNanos = segment.speechStartedNanos,
                                endpointNanos = segment.endpointNanos
                            )
                            if (!segment.isFinal && caption != null) onRecognizedText(segment.segmentId, result.text)
                            if (caption == null) {
                                if (segment.isFinal) captionRepository.discardPartial(
                                    segment.sessionId, segment.segmentId, segment.revision
                                )
                                return@collect
                            }
                            captionRepository.upsertCaption(caption)
                            val published = metrics?.now() ?: 0L
                            if (lastPublishedSegment != segment.segmentId) {
                                metrics?.elapsed("speech_start_to_first_caption_ms", segment.speechStartedNanos, published)
                                lastPublishedSegment = segment.segmentId
                            }
                            if (segment.isFinal) {
                                metrics?.elapsed("endpoint_to_final_caption_ms", segment.endpointNanos, published)
                                metrics?.count("final_captions_published")
                            }
                            // A queued final will translate the complete phrase.
                            if (segment.isFinal || !recognition.hasPending(segment.segmentId)) {
                                translations.submit(caption, published, settings.translatePartials, segment)
                            }
                        }
                    } finally { translations.close() }
                }
                launch { translations.run(warmUp = settings.sourceLanguage != settings.targetLanguage) }
            }
            captureFailure?.let { throw it }
            check(!overloaded) {
                if (rejectedFinal) "Speech recognition fell behind. Some recent speech could not be captioned. Try a faster speech model."
                else "Speech recognition fell behind and stopped listening. Start again with a faster speech model."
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
                AppContainer.setProcessingDelayed(false)
                glassesPresenter?.stop()
                glassesPresenter = null
                if (cleanupOnFinalize) {
                    val cleanupTimedOut = withTimeoutOrNull(AppConfig.AUDIO_SOURCE_CLEANUP_TIMEOUT_MS) {
                        try { cleanupCapture() } catch (e: Exception) {
                            captionRepository.setSessionState(SessionState.FatalError(
                                AppError.ResourceFailure("audio source cleanup", e.message ?: "Cannot release audio source")
                            ))
                        }
                        true
                    } == null
                    if (cleanupTimedOut) {
                        captionRepository.setSessionState(SessionState.FatalError(
                            AppError.ResourceFailure("audio source cleanup", "Timed out while releasing audio capture")
                        ))
                    }
                }
                try { recognizer.release() } catch (e: Exception) {
                    captionRepository.setSessionState(SessionState.FatalError(
                        AppError.ResourceFailure("speech model cleanup", e.message ?: "Cannot release speech model")
                    ))
                }
                try { translator.release() } catch (e: Exception) {
                    captionRepository.setSessionState(SessionState.FatalError(
                        AppError.ResourceFailure("translation model cleanup", e.message ?: "Cannot release translation model")
                    ))
                }
                recognition.cancel()
                partialPacer.reset()
                stabilizer.clearAll()
                // A cancelled or timed-out drain must not leave translations pending forever.
                captionRepository.captions.value.filter {
                    it.sessionId == sessionId && it.translationStatus == TranslationStatus.PENDING
                }.forEach {
                    captionRepository.updateTranslation(it.sessionId, it.segmentId, it.revision, "", TranslationStatus.FAILED)
                }
                captionRepository.setAudioLevel(0f)
                metrics?.elapsed("session_duration_ms", started)
                metrics?.finish(sessionId)
            }
        }
    }

    private suspend fun requestStopCapture() {
        val timedOut = withTimeoutOrNull(AppConfig.AUDIO_SOURCE_CLEANUP_TIMEOUT_MS) {
            stopCapture()
            true
        } == null
        if (timedOut) {
            captionRepository.setSessionState(SessionState.FatalError(
                AppError.ResourceFailure("audio source stop", "Timed out while stopping audio capture")
            ))
        }
    }

    private fun obsoletePartial(segment: SpeechSegment, queue: CoalescingQueue<SpeechSegment>): Boolean {
        if (segment.isFinal || !queue.hasPending(segment.segmentId)) return false
        metrics?.count("recognition_partial_stale")
        return true
    }

    private suspend fun recognize(
        segment: SpeechSegment,
        hasPendingItems: () -> Boolean
    ): RecognitionResult = coroutineScope {
        val requestStart = metrics?.now() ?: 0L
        val started = System.nanoTime()
        latestRecognitionMs = 0L
        partialPacer.begin()
        AppContainer.setProcessingDelayed(
            ProcessingDelayState.isDelayed(latestQueueAgeMs, 0)
        )
        val delayWatchdog = launch {
            delay(ProcessingDelayState.RECOGNITION_DELAY_THRESHOLD_MS.toLong())
            AppContainer.setProcessingDelayed(true)
        }
        try {
            recognizer.recognize(segment).also {
                metrics?.elapsed("recognition_request_ms", requestStart)
                latestRecognitionMs = (System.nanoTime() - started) / 1_000_000L
                metrics?.count(
                    "processing_delayed",
                    if (ProcessingDelayState.isDelayed(latestQueueAgeMs, latestRecognitionMs)) 1 else 0
                )
            }
        } finally {
            delayWatchdog.cancel()
            AppContainer.setProcessingDelayed(
                hasPendingItems() && ProcessingDelayState.isDelayed(latestQueueAgeMs, latestRecognitionMs)
            )
            partialPacer.end(System.nanoTime() - started)
            partialPacer.intervalForSnapshot()?.let { metrics?.sample("recognition_partial_interval_ms", it.toLong()) }
        }
    }

    suspend fun pause() = finish(SessionState.Paused)
    suspend fun resume() = start()
    suspend fun stop() = finish(SessionState.Idle)

    fun processingDelayed(): Boolean =
        ProcessingDelayState.isDelayed(latestQueueAgeMs, latestRecognitionMs)

    private suspend fun finish(state: SessionState) = lifecycleMutex.withLock {
        cleanupOnFinalize = state != SessionState.Paused
        val previousState = captionRepository.sessionState.value
        val preparing = previousState == SessionState.Preparing
        if (previousState !is SessionState.FatalError) captionRepository.setSessionState(SessionState.Stopping)
        requestStopCapture()
        val job = pipelineJob
        // Finish endpointing and queued finals on ordinary Stop/Pause, with a bounded drain.
        if (preparing) job?.cancelAndJoin()
        else if (withTimeoutOrNull(AppConfig.SESSION_DRAIN_TIMEOUT_MS) { job?.join(); true } == null) {
            job?.cancelAndJoin()
            if (captionRepository.sessionState.value !is SessionState.FatalError) {
                captionRepository.setSessionState(SessionState.FatalError(AppError.ResourceFailure(
                    "caption session", "Processing timed out while stopping. Some speech or translations may be missing."
                )))
            }
        }
        pipelineJob = null
        captionRepository.setAudioLevel(0f)
        if (captionRepository.sessionState.value !is SessionState.FatalError) {
            captionRepository.setSessionState(state)
        }
    }
}
