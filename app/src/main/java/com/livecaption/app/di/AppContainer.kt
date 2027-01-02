package com.livecaption.app.di

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import android.os.Process
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.audio.PhoneAudioSource
import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.data.audio.SentenceBoundary
import com.livecaption.app.data.audio.VoiceActivityDetector
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.data.repository.DataStoreSettingsRepository
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.AsrThreadTuner
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.data.speech.SherpaRecognizer
import com.livecaption.app.data.speech.TwoStageRecognizer
import com.livecaption.app.data.translation.BergamotTranslator
import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.glasses.GlassesConnection
import com.livecaption.app.domain.glasses.GlassesLifecycle
import com.livecaption.app.domain.glasses.ReplaceableGlassesConnection
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.data.glasses.fake.FakeGlassesAdapter
import com.livecaption.app.domain.glasses.GlassesDisplay
import com.livecaption.app.service.GlassesDisplayMode
import com.livecaption.app.service.GlassesDisplayPolicy
import com.livecaption.app.domain.repository.CaptionRepository
import com.livecaption.app.domain.repository.SettingsRepository
import com.livecaption.app.service.CaptionPipeline
import com.livecaption.app.service.PartialDecodePacer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manual application-scoped dependency injection.
 * - Repositories and ModelManager are singletons (application-scoped).
 * - Audio capture, ASR, translation, and pipeline are created per session.
 * - Only one active microphone session is allowed at a time.
 * - Resource ownership: the pipeline owns its recognizer, translator, and VAD;
 *   the container owns repositories and ModelManager.
 */
object AppContainer {

    private const val METRICS_TAG = "CaptionMetrics"
    private lateinit var appContext: Context

    @Volatile
    private var captionRepositoryInstance: CaptionRepository? = null

    @Volatile
    private var settingsRepositoryInstance: SettingsRepository? = null

    @Volatile
    private var modelManagerInstance: ModelManager? = null

    @Volatile
    private var glassesConnectionInstance: GlassesConnection? = null

    @Volatile
    private var glassesLifecycleInstance: GlassesLifecycle? = null

    @Volatile
    private var pendingGlassesConnection: GlassesConnection? = null

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val activeSession = AtomicBoolean(false)
    private val _processingDelayed = MutableStateFlow(false)
    val processingDelayed: StateFlow<Boolean> = _processingDelayed.asStateFlow()

    fun setProcessingDelayed(delayed: Boolean) {
        _processingDelayed.value = delayed
    }
    @Volatile
    private var selectedAudioSource: AudioSource? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val glassesDisplay: GlassesDisplay?
    get() = synchronized(this) {
        if (glassesLifecycle.state.value.connection ==
            com.livecaption.app.domain.glasses.GlassesLifecycleState.Connected &&
            glassesConnectionInstance is GlassesDisplay
        ) {
            glassesConnectionInstance as? GlassesDisplay
        } else null
    }

    fun selectAudioSource(source: AudioSource?) {
        synchronized(this) {
            if (activeSession.get()) return
            selectedAudioSource = source
        }
    }

    val captionRepository: CaptionRepository
        get() = captionRepositoryInstance ?: synchronized(this) {
            captionRepositoryInstance ?: InMemoryCaptionRepository().also {
                captionRepositoryInstance = it
            }
        }

    val settingsRepository: SettingsRepository
        get() = settingsRepositoryInstance ?: synchronized(this) {
            settingsRepositoryInstance ?: DataStoreSettingsRepository(appContext).also {
                settingsRepositoryInstance = it
            }
        }

    val modelManager: ModelManager
        get() = modelManagerInstance ?: synchronized(this) {
            modelManagerInstance ?: ModelManager(appContext, ::isSessionActive).also {
                modelManagerInstance = it
            }
        }

    val glassesLifecycle: GlassesLifecycle
        get() = glassesLifecycleInstance ?: synchronized(this) {
            glassesLifecycleInstance ?: GlassesLifecycle(
                glassesConnectionInstance ?: FakeGlassesAdapter().also {
                    glassesConnectionInstance = it
                },
                onSourceChanged = { source ->
                    if (source == GlassesInputSource.GLASSES) {
                        val audioSource = glassesConnectionInstance as? AudioSource
                        if (audioSource == null) false
                        else {
                            selectAudioSource(audioSource)
                            true
                        }
                    } else {
                        selectAudioSource(null)
                        true
                    }
                },
                onCaptureStopRequested = {
                    captionRepository.setSessionState(
                        SessionState.FatalError(
                            AppError.ResourceFailure(
                                "smart glasses",
                                "Glasses disconnected during capture"
                            )
                        )
                    )
                }
            ).also { lifecycle ->
                glassesLifecycleInstance = lifecycle
                lifecycle.observeConnectionState(applicationScope)
                applicationScope.launch {
                    captionRepository.sessionState.collect { session ->
                        lifecycle.setSessionActive(
                            session == SessionState.Preparing ||
                                session == SessionState.Listening ||
                                session == SessionState.Paused ||
                                session == SessionState.Stopping
                        )
                    }
                }
            }
        }

    fun configureGlassesConnection(connection: GlassesConnection) {
        synchronized(this) {
            if (activeSession.get()) {
                pendingGlassesConnection = connection
                return@synchronized
            }
            val previous = glassesConnectionInstance
            if (previous !== connection && previous is ReplaceableGlassesConnection) {
                previous.releaseObserver()
            }
            glassesConnectionInstance = connection
            glassesLifecycle.replaceConnection(connection)
        }
    }

    /**
     * Creates a pipeline for a new microphone session.
     * Fails with IllegalStateException if a session is already active.
     * The caller (CaptionService) must call [releaseSession] when the session ends.
     */
    suspend fun createPipeline(
        scope: CoroutineScope,
        selectedSource: AudioSource? = null
    ): CaptionPipeline = withContext(Dispatchers.IO) {
        val sourceAtCreation = synchronized(this) {
            check(activeSession.compareAndSet(false, true)) { "A microphone session is already active" }
            selectedAudioSource
        }
        try {
            check(glassesLifecycle.canStartCapture()) {
                "Connect glasses and verify microphone availability before starting capture"
            }
            val initialSettings = settingsRepository.settings.first()
            val measure = Log.isLoggable(METRICS_TAG, Log.DEBUG)
            val verificationStart = if (measure) System.nanoTime() else 0L
            modelManager.withInstalledModels(initialSettings.sourceLanguage) { needed ->
                val verificationMs = if (measure) (System.nanoTime() - verificationStart) / 1_000_000 else null
                val metrics = if (measure) SessionMetrics(
                    { true }, { Log.d(METRICS_TAG, it) }, cpuMillis = Process::getElapsedCpuTime
                ) else null
                val modelsDir = File(appContext.filesDir, AppConfig.MODELS_DIR_NAME)
                val vadModel = File(modelsDir, "silero-vad/silero_vad.onnx")
                val lowRam = appContext.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
                val asrSpec = modelManager.resolveAsrModel(initialSettings.preferQualityModel, isLowRam = lowRam)
                val fastSpec = if (initialSettings.preferQualityModel && !lowRam)
                    modelManager.resolveAsrModel(preferQuality = false, isLowRam = false) else asrSpec
                val numThreads = AsrThreadTuner.selectNumThreads(
                    isLowRam = lowRam,
                    availableProcessors = Runtime.getRuntime().availableProcessors(),
                    override = initialSettings.asrThreadsOverride
                )
                metrics?.sample("asr_num_threads", numThreads.toLong())
                val pacer = PartialDecodePacer(
                    if (lowRam) AppConfig.LOW_RAM_PARTIAL_DECODE_INTERVAL_MS else AppConfig.PARTIAL_DECODE_INTERVAL_MS
                )
                val sentenceBoundary = SentenceBoundary()
                val segmentationProfile = SegmentationProfile.forCondition(
                    language = initialSettings.sourceLanguage,
                    noisyEnvironment = initialSettings.noisyEnvironment
                )
                val recorder = AudioRecorder(
                    metrics = metrics,
                    enableNoiseSuppressor = initialSettings.noisyEnvironment
                )
                val audioSource = selectedSource ?: sourceAtCreation ?: PhoneAudioSource(recorder)
                val vad = VoiceActivityDetector(vadModel.absolutePath, metrics, segmentationProfile)
                fun whisper(spec: ModelManager.ModelSpec): SherpaRecognizer {
                    val directory = File(modelsDir, spec.id)
                    fun path(part: String) = File(directory, spec.files.first { part in it.name }.name).absolutePath
                    return SherpaRecognizer(path("encoder"), path("decoder"), path("tokens"), metrics, numThreads)
                }
                val recognizer = if (fastSpec.id == asrSpec.id) whisper(asrSpec)
                    else TwoStageRecognizer(whisper(fastSpec), whisper(asrSpec))
                val translator: TextTranslationEngine = if (initialSettings.sourceLanguage == initialSettings.targetLanguage) {
                    TextTranslationEngine { it }
                } else {
                    val spec = needed.first { it.type == "translation" }
                    val directory = File(modelsDir, spec.id)
                    BergamotTranslator(appContext, spec.files.associate { file ->
                        file.name.substringBefore('.') to File(directory, file.name)
                    })
                }
                CaptionPipeline(
                    segmentSource = { session ->
                        vad.segments(session, audioSource.frames().onEach {
                            captionRepository.setAudioLevel(it.rmsLevel)
                        }, pacer::intervalForSnapshot, sentenceBoundary::endsSentence)
                    },
                    stopCapture = audioSource::stop,
                    resetCapture = {
                        audioSource.start()
                    },
                    cleanupCapture = audioSource::cleanup,
                    glassesPolicy = GlassesDisplayPolicy(
                        mode = when (initialSettings.glassesDisplayMode) {
                            "ORIGINAL_ONLY" -> GlassesDisplayMode.ORIGINAL_ONLY
                            "ORIGINAL_AND_TRANSLATION" -> GlassesDisplayMode.ORIGINAL_AND_TRANSLATION
                            else -> GlassesDisplayMode.TRANSLATION_ONLY
                        },
                        maxCharacters = initialSettings.glassesMaxCharacters,
                        maxLines = initialSettings.glassesMaxLines,
                        updateIntervalMs = initialSettings.glassesUpdateIntervalMs.toLong(),
                        finalHoldMs = initialSettings.glassesFinalHoldMs.toLong()
                    ),
                    recognizer = recognizer,
                    stabilizer = CaptionStabilizer(), translator = translator,
                    captionRepository = captionRepository,
                    settingsProvider = { initialSettings }, scope = scope,
                    metrics = metrics, modelVerificationMs = verificationMs, partialPacer = pacer,
                    onRecognizedText = sentenceBoundary::update
                )
            }
        } catch (e: Exception) {
            releaseSession()
            throw e
        }
    }

    /** Releases the single-session guard. Must be called after pipeline.stop(). */
    fun releaseSession() {
        synchronized(this) {
            activeSession.set(false)
            val pending = pendingGlassesConnection
            if (pending != null) {
                pendingGlassesConnection = null
                val previous = glassesConnectionInstance
                if (previous !== pending && previous is ReplaceableGlassesConnection) {
                    previous.releaseObserver()
                }
                glassesConnectionInstance = pending
                glassesLifecycle.replaceConnection(pending)
            }
        }
    }

    fun isSessionActive(): Boolean = activeSession.get()
}
