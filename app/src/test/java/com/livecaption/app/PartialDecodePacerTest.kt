package com.livecaption.app

import com.livecaption.app.data.audio.SpeechSegmenter
import com.livecaption.app.service.PartialDecodePacer
import org.junit.Assert.*
import org.junit.Test

class PartialDecodePacerTest {
    @Test
    fun includesQueueAgeAndRecoversGradually() {
        val pacer = PartialDecodePacer(baseMs = 600)
        assertEquals(600, pacer.intervalForSnapshot())
        pacer.dequeued(400_000_000L)
        pacer.begin(partial = true)
        assertNull(pacer.intervalForSnapshot())
        pacer.end(800_000_000L)
        assertEquals(1400, pacer.intervalForSnapshot())
        pacer.dequeued(0L)
        pacer.begin(partial = false)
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
        pacer.begin(partial = true)
        repeat(30) { assertTrue(segmenter.accept(speech, true).isEmpty()) }
        val final = requireNotNull(segmenter.flush())
        assertTrue(final.isFinal)
        assertEquals(30 * 512, final.samples.size)
        assertTrue(final.samples.all { it == 42.toShort() })
    }
}
