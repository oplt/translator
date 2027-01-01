package com.livecaption.app

import android.Manifest
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.AudioRecorder
import com.livecaption.app.data.audio.PhoneAudioSource
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Confirms the phone adapter still captures ordered PCM frames on Android. */
class PhoneAudioSourceSmokeTest {
    @Test
    fun phoneMicrophoneProducesTimestampedFrames() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val source = PhoneAudioSource(AudioRecorder())
        try {
            runBlocking {
                source.start()
                val frames = withTimeout(10_000) { source.frames().take(2).toList() }
                assertEquals(2, frames.size)
                assertTrue(frames.all { it.sampleRateHz == AppConfig.SAMPLE_RATE_HZ })
                assertTrue(frames.all { it.samples.size == AppConfig.FRAME_SAMPLES })
                assertTrue(frames[1].timestampMs > frames[0].timestampMs)
                assertTrue(frames.all { it.capturedNanos > 0L })
            }
        } finally {
            runBlocking { source.cleanup() }
            activity.finish()
        }
    }
}
