package com.livecaption.app.di

import android.content.Context
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.audio.VoiceActivityDetector
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.data.repository.DataStoreSettingsRepository
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.data.speech.SherpaRecognizer
import com.livecaption.app.domain.repository.CaptionRepository
import com.livecaption.app.domain.repository.SettingsRepository
import com.livecaption.app.service.CaptionPipeline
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
            modelManager.withInstalledModels {
                val modelsDir = File(appContext.filesDir, AppConfig.MODELS_DIR_NAME)
                val vadModel = File(modelsDir, "silero-vad/silero_vad.onnx")
                val asrDir = File(modelsDir, "whisper-tiny-multilingual-int8")
                val recorder = AudioRecorder()
                val vad = VoiceActivityDetector(vadModel.absolutePath)
                val recognizer = SherpaRecognizer(
                    File(asrDir, "tiny-encoder.int8.onnx").absolutePath,
                    File(asrDir, "tiny-decoder.int8.onnx").absolutePath,
                    File(asrDir, "tiny-tokens.txt").absolutePath
                )
                CaptionPipeline(
                    segmentSource = { session ->
                        vad.segments(session, recorder.frames().onEach {
                            captionRepository.setAudioLevel(it.rmsLevel)
                        })
                    },
                    stopCapture = recorder::stop,
                    resetCapture = recorder::reset,
                    recognizer = recognizer,
                    stabilizer = CaptionStabilizer(), translator = recognizer,
                    captionRepository = captionRepository,
                    settingsProvider = { settingsRepository.settings.first() }, scope = scope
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
