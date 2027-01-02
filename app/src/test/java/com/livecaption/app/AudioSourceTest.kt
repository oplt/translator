package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.model.AudioFrame
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@kotlinx.coroutines.ExperimentalCoroutinesApi
class AudioSourceTest {

    private class FakeAudioSource : AudioSource {
        val framesFlow = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 16)
        var failAfterFrames: Int? = null
        var starts = 0
        var stops = 0
        var cleanups = 0

        override suspend fun start() { starts++ }
        override fun frames() = flow {
            var emitted = 0
            framesFlow.collect { frame ->
                emit(frame)
                emitted++
                if (emitted == failAfterFrames) error("capture stopped")
            }
        }
        override suspend fun stop() { stops++ }
        override suspend fun cleanup() { cleanups++ }
    }

    @Test
    fun orderedFramesKeepTimestampAndSampleOrder() = runTest {
        val source = FakeAudioSource()
        val received = mutableListOf<AudioFrame>()
        val collector = launch { source.frames().toList(received) }
        runCurrent()

        val first = frame(0L)
        val second = frame(20L)
        source.framesFlow.emit(first)
        runCurrent()
        source.framesFlow.emit(second)
        runCurrent()
        collector.cancelAndJoin()

        assertEquals(listOf(0L, 20L), received.map { it.timestampMs })
        assertTrue(received.first().samples.contentEquals(first.samples))
        assertTrue(received.last().samples.contentEquals(second.samples))
    }

    @Test
    fun sourceFailureIsObservableAndCleanupIsCalled() = runTest {
        val source = FakeAudioSource()
        source.failAfterFrames = 1
        var failure: Throwable? = null
        source.start()
        val received = mutableListOf<AudioFrame>()
        val collector = launch { source.frames().catch { failure = it }.toList(received) }
        runCurrent()
        source.framesFlow.emit(frame(0L))
        collector.join()
        source.stop()
        source.cleanup()

        assertEquals(listOf(0L), received.map { it.timestampMs })
        assertEquals(1, source.starts)
        assertEquals(1, source.stops)
        assertEquals(1, source.cleanups)
        assertEquals("capture stopped", failure?.message)
    }

    @Test
    fun pauseResumeAndCleanupHaveDistinctLifecycleCalls() = runTest {
        val source = FakeAudioSource()

        source.start()
        source.stop()
        source.start()
        source.stop()
        source.cleanup()

        assertEquals(2, source.starts)
        assertEquals(2, source.stops)
        assertEquals(1, source.cleanups)
    }

    @Test
    fun cancellationStopsCollectingFutureFrames() = runTest {
        val source = FakeAudioSource()
        val received = mutableListOf<AudioFrame>()
        val collector = launch {
            source.frames().collect { received += it }
        }
        runCurrent()

        source.framesFlow.emit(frame(0L))
        runCurrent()
        collector.cancelAndJoin()
        source.framesFlow.emit(frame(20L))
        advanceUntilIdle()

        assertEquals(listOf(0L), received.map { it.timestampMs })
    }

    private fun frame(timestampMs: Long) = AudioFrame(
        AppConfig.SAMPLE_RATE_HZ,
        ShortArray(AppConfig.FRAME_SAMPLES) { timestampMs.toShort() },
        timestampMs,
        0f
    )

}
