package com.livecaption.app

import com.livecaption.app.data.audio.SpeechSegmenter
import com.livecaption.app.service.PartialDecodePacer
import org.junit.Assert.*
import org.junit.Test

class PartialDecodePacerTest {
    @Test
    fun queuedFinalsSuppressNewPartialSnapshotsUntilBacklogClears() {
        val pacer = PartialDecodePacer()
        var finalsWaiting = true
        pacer.trackFinalBacklog { finalsWaiting }
        assertNull(pacer.intervalForSnapshot())
        finalsWaiting = false
        assertNotNull(pacer.intervalForSnapshot())
        pacer.reset()
        finalsWaiting = true
        assertNotNull(pacer.intervalForSnapshot())
    }
    @Test
    fun slowInferenceFallsBackToCompleteFinalsAndRecoversWhenItCatchesUp() {
        val pacer = PartialDecodePacer()
        pacer.begin()
        pacer.end(3_000_000_000L)
        assertNull("Do not repeatedly decode full partials when inference cannot keep up", pacer.intervalForSnapshot())
        val segmenter = SpeechSegmenter("test", partialIntervalMs = pacer::intervalForSnapshot)
        repeat(30) { assertTrue(segmenter.accept(ShortArray(512), true).isEmpty()) }
        assertEquals(30 * 512, requireNotNull(segmenter.flush()).samples.size)
        pacer.dequeued(0)
        pacer.begin()
        pacer.end(100_000_000L)
        assertNotNull(pacer.intervalForSnapshot())
    }

    @Test
    fun finalInferenceSuppressesOptionalSnapshotsWithoutLosingAudio() {
        val pacer = PartialDecodePacer()
        val segmenter = SpeechSegmenter("test", partialIntervalMs = pacer::intervalForSnapshot)
        pacer.begin()
        repeat(30) { assertTrue(segmenter.accept(ShortArray(512) { 42 }, true).isEmpty()) }
        assertEquals(30 * 512, requireNotNull(segmenter.flush()).samples.size)
        pacer.end(100_000_000L)
        assertNotNull(pacer.intervalForSnapshot())
    }

    @Test
    fun includesQueueAgeAndRecoversGradually() {
        val pacer = PartialDecodePacer(baseMs = 600)
        assertEquals(600, pacer.intervalForSnapshot())
        pacer.dequeued(400_000_000L)
        pacer.begin()
        assertNull(pacer.intervalForSnapshot())
        pacer.end(800_000_000L)
        assertEquals(1400, pacer.intervalForSnapshot())
        pacer.dequeued(0L)
        pacer.begin()
        pacer.end(100_000_000L)
        assertEquals(1200, pacer.intervalForSnapshot())
        pacer.reset()
        assertEquals(600, pacer.intervalForSnapshot())
    }

    @Test
    fun suppressedPartialsStillAllowFinalWithCompletePcm() {
        val pacer = PartialDecodePacer()
        val segmenter = SpeechSegmenter("test", partialIntervalMs = pacer::intervalForSnapshot)
        val speech = ShortArray(512) { 42 }
        pacer.begin()
        repeat(30) { assertTrue(segmenter.accept(speech, true).isEmpty()) }
        val final = requireNotNull(segmenter.flush())
        assertTrue(final.isFinal)
        assertEquals(30 * 512, final.samples.size)
        assertTrue(final.samples.all { it == 42.toShort() })
    }
}
