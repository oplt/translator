package com.livecaption.app

import android.Manifest
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.glasses.simulator.XgGlassSimulatorAdapter
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.service.CaptionPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** Manual Phase 0 acceptance: speak "Goedemorgen" into the emulator host microphone. */
class Phase0LiveSpeechTest {
    @Test
    fun liveDutchSpeechProducesEnglishOnSimulatedDisplay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase0Live") == "true")
        val models = AppContainer.modelManager
        assertTrue("Install VAD, base Whisper, and Dutch-English Bergamot before the live check",
            listOf("silero-vad", "whisper-base-multilingual-int8", "bergamot-nl-en")
                .all(models::isInstalled))

        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val displayed = AtomicReference("")
        val adapter = XgGlassSimulatorAdapter(activity, displaySink = displayed::set)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        runBlocking {
            val settings = AppContainer.settingsRepository.settings.first()
            var pipeline: CaptionPipeline? = null
            try {
                AppContainer.configureGlassesConnection(adapter)
                AppContainer.glassesLifecycle.connect().getOrThrow()
                AppContainer.settingsRepository.updateSettings(settings.copy(
                    sourceLanguage = Language.DUTCH,
                    targetLanguage = Language.ENGLISH,
                    preferQualityModel = true
                ))
                AppContainer.captionRepository.clearHistory()
                pipeline = AppContainer.createPipeline(scope, adapter)
                pipeline.start()
                withTimeout(30_000) {
                    while (AppContainer.captionRepository.sessionState.value != SessionState.Listening) {
                        check(AppContainer.captionRepository.sessionState.value !is SessionState.FatalError) {
                            "Live capture failed before listening"
                        }
                        delay(100)
                    }
                }
                instrumentation.sendStatus(0, Bundle().apply {
                    putString(Instrumentation.REPORT_KEY_STREAMRESULT,
                        "Phase 0 live check: say 'Goedemorgen' into the emulator host microphone now")
                })
                val caption = withTimeout<Caption>(90_000) {
                    var completed: Caption? = null
                    while (completed == null) {
                        val state = AppContainer.captionRepository.sessionState.value
                        check(state !is SessionState.FatalError) { "Live capture failed: $state" }
                        completed = AppContainer.captionRepository.captions.value.firstOrNull {
                            it.isFinal && it.translationStatus == TranslationStatus.COMPLETED
                        }
                        if (completed == null) delay(100)
                    }
                    checkNotNull(completed)
                }
                assertTrue("The Dutch source caption did not match the spoken phrase",
                    caption.originalText.contains("goedemorgen", ignoreCase = true))
                assertTrue("The English translation did not match the spoken phrase",
                    caption.translatedText?.contains("good morning", ignoreCase = true) == true)
                withTimeout(5_000) {
                    while (!displayed.get().contains("good morning", ignoreCase = true)) delay(50)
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
}
