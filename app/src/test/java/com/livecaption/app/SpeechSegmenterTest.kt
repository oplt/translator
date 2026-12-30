package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.SpeechSegmenter
import com.livecaption.app.domain.model.SpeechSegment
import org.junit.Assert.*
import org.junit.Test

class SpeechSegmenterTest {
    @Test
    fun silenceDoesNotEmitCaptions() {
        val segmenter = SpeechSegmenter("s")
        repeat(1_000) { assertTrue(segmenter.accept(ShortArray(512), false).isEmpty()) }
        assertNull(segmenter.flush())
    }

    @Test
    fun partialsAndFinalUseStableIdAndIncreasingRevisions() {
        val segmenter = SpeechSegmenter("s")
        val results = mutableListOf<SpeechSegment>()
        repeat(20) { results += segmenter.accept(ShortArray(512) { 100 }, true) }
        repeat(16) { results += segmenter.accept(ShortArray(512), false) }
        assertTrue(results.size > 1)
        assertEquals(1, results.map { it.segmentId }.distinct().size)
        assertEquals(results.indices.toList(), results.map { it.revision })
        assertTrue(results.last().isFinal)
        assertEquals(0L, results.first().startTimestampMs)
        assertNull(segmenter.flush())
    }

    @Test
    fun longSpeechSplitsIntoBoundedFinalSegments() {
        val segmenter = SpeechSegmenter("s")
        val results = mutableListOf<SpeechSegment>()
        repeat(2_000) { results += segmenter.accept(ShortArray(512), true) }
        segmenter.flush()?.let { results += it }
        val finals = results.filter { it.isFinal }
        assertTrue(finals.size >= 6)
        assertTrue(results.all { it.samples.size <= AppConfig.SAMPLE_RATE_HZ * 10 })
        assertEquals(finals.size, finals.map { it.segmentId }.distinct().size)
        assertEquals(2_000 * 512, finals.sumOf { it.samples.size })
    }

    @Test
    fun preRollAndFlushRetainOnsetWithoutDuplicatingSamples() {
        val segmenter = SpeechSegmenter("s")
        repeat(20) { segmenter.accept(ShortArray(512) { 1 }, false) }
        repeat(10) { segmenter.accept(ShortArray(512) { 2 }, true) }
        val final = segmenter.flush()!!
        assertEquals(6 * 512 + 10 * 512, final.samples.size)
        assertTrue(final.samples.take(6 * 512).all { it == 1.toShort() })
        assertEquals(14 * 32L, final.startTimestampMs)
        assertNull(segmenter.flush())
    }
}
