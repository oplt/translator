package com.livecaption.app

import android.Manifest
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.glasses.simulator.XgGlassSimulatorAdapter
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.model.AudioFrame
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

/** Opt-in native replay: PCM → VAD → Whisper → Bergamot → repository → simulator display. */
class Phase0ReplayTest {
    @Test
    fun dutchSpeechReachesSimulatedDisplay() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase0Replay") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val models = AppContainer.modelManager
        assertTrue("Install the VAD, base Whisper, and Dutch-English Bergamot models before replay",
            listOf("silero-vad", "whisper-base-multilingual-int8", "bergamot-nl-en")
                .all(models::isInstalled))
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val shown = Collections.synchronizedList(mutableListOf<String>())
        val adapter = XgGlassSimulatorAdapter(activity) { shown += it }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        runBlocking {
            val settings = AppContainer.settingsRepository.settings.first()
            var pipeline: com.livecaption.app.service.CaptionPipeline? = null
            try {
                AppContainer.configureGlassesConnection(adapter)
                AppContainer.glassesLifecycle.connect().getOrThrow()
                AppContainer.settingsRepository.updateSettings(settings.copy(
                    sourceLanguage = com.livecaption.app.domain.model.Language.DUTCH,
                    targetLanguage = com.livecaption.app.domain.model.Language.ENGLISH,
                    preferQualityModel = true
                ))
                AppContainer.captionRepository.clearHistory()
                pipeline = AppContainer.createPipeline(scope,
                    PcmReplaySource(readFixture(instrumentation.context)))
                pipeline.start()
                val caption = withTimeout<Caption>(120_000) {
                    var completed: Caption? = null
                    while (completed == null) {
                        val state = AppContainer.captionRepository.sessionState.value
                        check(state !is SessionState.FatalError) { "Replay failed: $state" }
                        completed = AppContainer.captionRepository.captions.value.firstOrNull {
                            it.isFinal && it.translationStatus == TranslationStatus.COMPLETED
                        }
                        if (completed == null) delay(100)
                    }
                    checkNotNull(completed)
                }
                assertTrue(caption.originalText.isNotBlank())
                assertTrue(caption.translatedText?.isNotBlank() == true)
                assertTrue(caption.sourceLanguage == Language.DUTCH)
                assertTrue(caption.targetLanguage == Language.ENGLISH)
                withTimeout(5_000) {
                    while (shown.none { it == caption.translatedText }) delay(50)
                }
            } finally {
                pipeline?.stop()
                AppContainer.releaseSession()
                AppContainer.settingsRepository.updateSettings(settings)
                AppContainer.glassesLifecycle.disconnect()
                adapter.releaseObserver()
                scope.cancel()
                activity.finish()
            }
        }
    }

    private fun readFixture(context: android.content.Context): ShortArray {
        val bytes = context.assets.open("phase0/nl-3s.pcm").use { it.readBytes() }
        require(bytes.size % 2 == 0)
        return ShortArray(bytes.size / 2).also {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
        }
    }

    private class PcmReplaySource(private val samples: ShortArray) : AudioSource {
        override suspend fun start() = Unit
        override fun frames(): Flow<AudioFrame> = flow {
            val padded = samples + ShortArray(AppConfig.SAMPLE_RATE_HZ)
            for (start in padded.indices step AppConfig.FRAME_SAMPLES) {
                val end = minOf(start + AppConfig.FRAME_SAMPLES, padded.size)
                val slice = padded.copyOfRange(start, end)
                emit(AudioFrame(AppConfig.SAMPLE_RATE_HZ, slice,
                    end * 1_000L / AppConfig.SAMPLE_RATE_HZ, AudioFrame.computeRms(slice)))
                delay(32)
            }
            awaitCancellation()
        }
        override suspend fun stop() = Unit
        override suspend fun cleanup() = Unit
    }
}
