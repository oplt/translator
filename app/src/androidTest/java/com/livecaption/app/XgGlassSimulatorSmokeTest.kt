package com.livecaption.app

import android.Manifest
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.glasses.simulator.XgGlassSimulatorAdapter
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.service.GlassesCaptionPresenter
import com.livecaption.app.service.GlassesDisplayPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean

/** Exercises the actual simulator display sink and AudioRecord microphone on an emulator. */
class XgGlassSimulatorSmokeTest {
    @Test
    fun presenterShowsCurrentCaptionAndClearsNewSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val displayed = AtomicReference("")
        val adapter = XgGlassSimulatorAdapter(activity, displaySink = displayed::set)
        val repository = InMemoryCaptionRepository()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val presenter = GlassesCaptionPresenter(
            repository, adapter, scope,
            GlassesDisplayPolicy(updateIntervalMs = 0, finalHoldMs = 0)
        )
        try {
            runBlocking {
                withTimeout(15_000) { adapter.connect().getOrThrow() }
                presenter.beginSession("current")
                presenter.start()
                repository.upsertCaption(displayCaption("current", 1, "Hallo", null, false))
                withTimeout(5_000) { while (displayed.get() != "Hallo") delay(20) }
                repository.upsertCaption(displayCaption("current", 2, "Hallo", "Hello", true))
                withTimeout(5_000) { while (displayed.get() != "Hello") delay(20) }
                presenter.beginSession("next")
                withTimeout(5_000) { while (displayed.get() != "") delay(20) }
                repository.upsertCaption(displayCaption("current", 3, "Stale", "Stale", true,
                    segmentId = "old-phrase"))
                delay(200)
                assertEquals("", displayed.get())
            }
        } finally {
            runBlocking {
                presenter.stop()
                adapter.disconnect()
            }
            adapter.releaseObserver()
            scope.cancel()
            activity.finish()
        }
    }

    private fun displayCaption(
        sessionId: String,
        revision: Int,
        original: String,
        translation: String?,
        final: Boolean,
        segmentId: String = "phrase"
    ) = Caption(
        sessionId = sessionId,
        segmentId = segmentId,
        revision = revision,
        createdAtMs = 1,
        updatedAtMs = revision.toLong(),
        originalText = original,
        translatedText = translation,
        sourceLanguage = Language.DUTCH,
        targetLanguage = Language.ENGLISH,
        isFinal = final,
        translationStatus = if (translation == null) TranslationStatus.PENDING
        else TranslationStatus.COMPLETED
    )

    @Test
    fun simulatorMicrophoneKeepsEmittingAfterScreenSleeps() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val adapter = XgGlassSimulatorAdapter(activity) { }
        try {
            runBlocking {
                withTimeout(15_000) { adapter.connect().getOrThrow() }
                adapter.start()
                val screenSleeping = AtomicBoolean(false)
                val nextFrame = async {
                    withTimeout(10_000) { adapter.frames().first { screenSleeping.get() } }
                }
                delay(300)
                instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_SLEEP").close()
                screenSleeping.set(true)
                assertEquals(AppConfig.FRAME_SAMPLES, nextFrame.await().samples.size)
            }
        } finally {
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
            runBlocking {
                adapter.stop()
                adapter.disconnect()
            }
            adapter.releaseObserver()
            activity.finish()
        }
    }

    @Test
    fun simulatorDisplaysTextAndCapturesPcm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val displayed = AtomicReference<String>()
        val adapter = XgGlassSimulatorAdapter(activity, displaySink = displayed::set)
        try {
            runBlocking {
                withTimeout(15_000) { adapter.connect().getOrThrow() }
                adapter.show("Phase 0 display check").getOrThrow()
                assertEquals("Phase 0 display check", displayed.get())
                adapter.clear().getOrThrow()
                assertEquals("", displayed.get())

                adapter.start()
                val frame = withTimeout(10_000) { adapter.frames().first() }
                assertEquals(AppConfig.SAMPLE_RATE_HZ, frame.sampleRateHz)
                assertEquals(AppConfig.FRAME_SAMPLES, frame.samples.size)
                assertTrue(frame.capturedNanos > 0L)
            }
        } finally {
            runBlocking {
                adapter.stop()
                adapter.disconnect()
            }
            adapter.releaseObserver()
            activity.finish()
        }
    }

    @Test
    fun saturatedMicrophoneQueueReportsFailureWithoutDrainingOldAudio() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val adapter = XgGlassSimulatorAdapter(activity, maxQueuedChunks = 32) { }
        try {
            runBlocking {
                withTimeout(15_000) { adapter.connect().getOrThrow() }
                adapter.start()
                val failure = runCatching {
                    withTimeout(5_000) { adapter.frames().collect { delay(300) } }
                }.exceptionOrNull()
                assertTrue("Expected a prompt queue-saturation error, got $failure",
                    failure is IllegalStateException &&
                        failure.message?.contains("queue saturated") == true &&
                        failure.message?.contains("Speech may have been missed") == true)
            }
        } finally {
            runBlocking {
                adapter.stop()
                adapter.disconnect()
            }
            adapter.releaseObserver()
            activity.finish()
        }
    }
}
