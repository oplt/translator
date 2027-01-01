package com.livecaption.app

import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.data.audio.VoiceActivityDetector
import com.livecaption.app.domain.model.AudioFrame
import com.livecaption.app.domain.model.SpeechSegment
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class VadCaptureFailureTest {
    @Test
    fun frameGapIsReportedAfterActiveSpeechIsFlushed() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("vadFailureFixture") == "true")
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val frames = flow {
            emit(AudioFrame(16_000, ShortArray(320) { 1000 }, 20L, 0f))
            emit(AudioFrame(16_000, ShortArray(320) { 1000 }, 100L, 0f))
            awaitCancellation()
        }
        val received = mutableListOf<SpeechSegment>()
        var failure: Throwable? = null

        withTimeout(1_000) {
            VoiceActivityDetector(File(cache, "vad-failure.onnx").path,
                profile = SegmentationProfile(minSilenceMs = 2_000))
                .segments("gap", frames, partialIntervalMs = { null })
                .catch { failure = it }
                .collect { received += it }
        }

        assertTrue(received.all { it.isFinal })
        assertTrue(failure?.message?.startsWith("Audio frame gap:") == true)
    }

    @Test
    fun sourceFailureFlushesActiveSpeechBeforeReportingError() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("vadFailureFixture") == "true")
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = ByteBuffer.wrap(File(cache, "vad-failure.pcm").readBytes())
            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(input.remaining()).also { input.get(it) }
        val frames = flow {
            for (start in pcm.indices step 320) {
                val end = minOf(start + 320, pcm.size)
                emit(AudioFrame(16_000, pcm.copyOfRange(start, end), end * 1000L / 16_000, 0f))
            }
            error("capture stopped")
        }
        val received = mutableListOf<SpeechSegment>()
        var failure: Throwable? = null
        VoiceActivityDetector(File(cache, "vad-failure.onnx").path,
            profile = SegmentationProfile(minSilenceMs = 2_000))
            .segments("s", frames, partialIntervalMs = { null })
            .catch { failure = it }
            .collect { received += it }
        val final = received.single()
        assertTrue("Speech should be flushed before the capture error", final.isFinal)
        assertEquals(pcm.size * 1000L / 16_000, final.endTimestampMs)
        assertEquals("capture stopped", failure?.message)
    }
}
