package com.livecaption.app.di

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import android.os.Process
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.data.audio.VoiceActivityDetector
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.data.repository.DataStoreSettingsRepository
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.AsrThreadTuner
import com.livecaption.app.data.translation.BergamotTranslator
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.data.speech.SherpaRecognizer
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

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val activeSession = AtomicBoolean(false)

    fun init(context: Context) {
        appContext = context.applicationContext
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

    /**
     * Creates a pipeline for a new microphone session.
     * Fails with IllegalStateException if a session is already active.
     * The caller (CaptionService) must call [releaseSession] when the session ends.
     */
    suspend fun createPipeline(scope: CoroutineScope): CaptionPipeline = withContext(Dispatchers.IO) {
        check(activeSession.compareAndSet(false, true)) { "A microphone session is already active" }
        try {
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
                val asrSpec = modelManager.resolveAsrModel(initialSettings.preferQualityModel)
                val asrDir = File(modelsDir, asrSpec.id)
                val encoderFile = asrSpec.files.firstOrNull { "encoder" in it.name }?.name ?: "tiny-encoder.int8.onnx"
                val decoderFile = asrSpec.files.firstOrNull { "decoder" in it.name }?.name ?: "tiny-decoder.int8.onnx"
                val tokensFile = asrSpec.files.firstOrNull { "tokens" in it.name }?.name ?: "tiny-tokens.txt"
                val lowRam = appContext.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
                val numThreads = AsrThreadTuner.selectNumThreads(
                    isLowRam = lowRam,
                    availableProcessors = Runtime.getRuntime().availableProcessors(),
                    override = initialSettings.asrThreadsOverride
                )
                metrics?.sample("asr_num_threads", numThreads.toLong())
                val pacer = PartialDecodePacer(
                    if (lowRam) AppConfig.LOW_RAM_PARTIAL_DECODE_INTERVAL_MS else AppConfig.PARTIAL_DECODE_INTERVAL_MS
                )
                val segmentationProfile = SegmentationProfile.forCondition(
                    language = initialSettings.sourceLanguage,
                    noisyEnvironment = initialSettings.noisyEnvironment
                )
                val recorder = AudioRecorder(
                    metrics = metrics,
                    enableNoiseSuppressor = initialSettings.noisyEnvironment
                )
                val vad = VoiceActivityDetector(vadModel.absolutePath, metrics, segmentationProfile)
                val recognizer = SherpaRecognizer(
                    File(asrDir, encoderFile).absolutePath,
                    File(asrDir, decoderFile).absolutePath,
                    File(asrDir, tokensFile).absolutePath,
                    metrics,
                    numThreads = numThreads
                )
                val translation = needed.firstOrNull { it.type == "translation" }
                val translator = if (translation == null) {
                    TextTranslationEngine { error("English captions do not require translation") }
                } else {
                    val directory = File(modelsDir, translation.id)
                    BergamotTranslator(appContext, translation.files.associate {
                        it.name.substringBefore('.') to File(directory, it.name)
                    })
                }
                CaptionPipeline(
                    segmentSource = { session ->
                        vad.segments(session, recorder.frames().onEach {
                            captionRepository.setAudioLevel(it.rmsLevel)
                        }, pacer::intervalForSnapshot)
                    },
                    stopCapture = recorder::stop,
                    resetCapture = recorder::reset,
                    recognizer = recognizer,
                    stabilizer = CaptionStabilizer(), translator = translator,
                    captionRepository = captionRepository,
                    settingsProvider = { initialSettings }, scope = scope,
                    metrics = metrics, modelVerificationMs = verificationMs, partialPacer = pacer
                )
            }
        } catch (e: Exception) {
            releaseSession()
            throw e
        }
    }

    /** Releases the single-session guard. Must be called after pipeline.stop(). */
    fun releaseSession() {
        activeSession.set(false)
    }

    fun isSessionActive(): Boolean = activeSession.get()
}
