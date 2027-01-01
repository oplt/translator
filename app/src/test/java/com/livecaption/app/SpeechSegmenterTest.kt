package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.data.audio.SpeechSegmenter
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SpeechSegment
import org.junit.Assert.*
import org.junit.Test

class SpeechSegmenterTest {
    @Test fun dutchPartialPunctuationDoesNotEndSpeechDuringAShortPause() {
        val boundary = com.livecaption.app.data.audio.SentenceBoundary()
        val profile = SegmentationProfile.forCondition(Language.DUTCH)
        val segmenter = SpeechSegmenter("s", profile, { 300 }, boundary::endsSentence)
        val partials = (0 until 10).flatMap { segmenter.accept(ShortArray(512) { 42 }, true) }
        val id = partials.first().segmentId
        boundary.update(id, "De trein vertrekt.")
        val silence = (0 until 8).flatMap { segmenter.accept(ShortArray(512), false) }
        assertTrue(silence.isEmpty())
        repeat(5) { segmenter.accept(ShortArray(512) { 43 }, true) }
        val final = (0 until 20).flatMap { segmenter.accept(ShortArray(512), false) }.single()
        assertEquals(id, final.segmentId)
        assertTrue(final.samples.contains(43.toShort()))
    }

    @Test fun dutchUnpunctuatedPhraseWaitsForLongerPause() {
        val boundary = com.livecaption.app.data.audio.SentenceBoundary()
        val segmenter = SpeechSegmenter("s", SegmentationProfile.forCondition(Language.DUTCH), { 300 }, boundary::endsSentence)
        val partials = (0 until 10).flatMap { segmenter.accept(ShortArray(512) { 42 }, true) }
        boundary.update(partials.first().segmentId, "De trein vertrekt en")
        assertTrue((0 until 10).flatMap { segmenter.accept(ShortArray(512), false) }.isEmpty())
        assertEquals(1, (0 until 12).flatMap { segmenter.accept(ShortArray(512), false) }.count { it.isFinal })
    }
    @Test
    fun forcedCutOverlapDoesNotTriggerDecodeBeforeEnoughNewAudio() {
        val segmenter = SpeechSegmenter("s", SegmentationProfile(
            retainShortContinuation = true, forcedCutOverlapMs = 320
        ))
        val window = ShortArray(512) { 42 }
        while (segmenter.accept(window, true).none { it.isFinal }) { }

        repeat(9) { assertTrue(segmenter.accept(window, true).isEmpty()) }
        val partial = segmenter.accept(window, true).single()
        assertFalse(partial.isFinal)
        assertEquals(320L + 320L, partial.durationMs)
        assertEquals(640L, segmenter.flush()!!.durationMs)
    }

    @Test
    fun continuousLiveSpeechProducesFinalsWithoutWaitingForSilence() {
        val segmenter = SpeechSegmenter("s", SegmentationProfile.forCondition(Language.DUTCH), partialIntervalMs = { null })
        val finals = (0 until 320).flatMap {
            segmenter.accept(ShortArray(512) { 100 }, true)
        }.filter { it.isFinal }

        assertTrue(finals.size >= 2)
        assertTrue(finals.all { it.forcedCut && it.durationMs <= 5_000 })
        assertTrue(finals[1].startTimestampMs < finals[0].endTimestampMs)
    }

    @Test
    fun shortDutchPhraseWithoutPunctuationWaitsForLongerPause() {
        val segmenter = SpeechSegmenter("s", SegmentationProfile.forCondition(Language.DUTCH))
        repeat(6) { segmenter.accept(ShortArray(512) { 100 }, true) }
        val results = (0 until 20).flatMap { segmenter.accept(ShortArray(512), false) }
        assertEquals(1, results.count { it.isFinal })
        assertNull(segmenter.flush())
    }

    @Test
    fun silenceDoesNotTriggerRedundantPartialDecodes() {
        val segmenter = SpeechSegmenter("s")
        repeat(10) { segmenter.accept(ShortArray(512) { 100 }, true) }
        val results = (0 until 20).flatMap { segmenter.accept(ShortArray(512), false) }
        assertEquals(1, results.size)
        assertTrue(results.single().isFinal)
    }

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

    @Test
    fun shortVoicedTailAfterForcedCutCanBeRetainedWithoutOverlappingPcm() {
        val segmenter = SpeechSegmenter("s", SegmentationProfile(retainShortContinuation = true))
        val frame = ShortArray(512) { 42 }
        var first: SpeechSegment? = null
        while (first == null) first = segmenter.accept(frame, true).firstOrNull { it.isFinal }
        assertTrue(first.forcedCut)

        repeat(3) { segmenter.accept(frame, true) }
        val tail = requireNotNull(segmenter.flush())
        assertFalse(tail.forcedCut)
        assertEquals(first.endTimestampMs, tail.startTimestampMs)
        assertEquals(3 * 512, tail.samples.size)
        assertTrue(tail.samples.all { it == 42.toShort() })
        assertNull(segmenter.flush())
    }

    @Test
    fun silenceBreaksForcedContinuationAndShortNoiseIsStillRejected() {
        val segmenter = SpeechSegmenter("s", SegmentationProfile(retainShortContinuation = true))
        val frame = ShortArray(512) { 42 }
        var cut = false
        while (!cut) cut = segmenter.accept(frame, true).any { it.forcedCut }
        repeat(10) { segmenter.accept(ShortArray(512), false) }
        segmenter.accept(frame, true)
        assertNull(segmenter.flush())
    }

    @Test
    fun forcedCutDuringShortPauseRetainsBoundaryContextAndBriefSpeechTail() {
        val profile = SegmentationProfile.forCondition(Language.DUTCH)
        val segmenter = SpeechSegmenter("s", profile, partialIntervalMs = { null })
        val voiced = ShortArray(512) { 42 }
        repeat(155) { assertTrue(segmenter.accept(voiced, true).isEmpty()) }
        val first = segmenter.accept(ShortArray(512), false).single()
        assertTrue(first.forcedCut)
        repeat(2) { assertTrue(segmenter.accept(ShortArray(512), false).isEmpty()) }
        segmenter.accept(voiced, true)
        val next = requireNotNull(segmenter.flush())
        assertEquals(first.endTimestampMs - 320L, next.startTimestampMs)
        assertEquals(320L + 3 * 32L, next.durationMs)
    }

    @Test
    fun forcedCutOverlapPreservesBoundaryAudioAndTimestamps() {
        val profile = SegmentationProfile(retainShortContinuation = true, forcedCutOverlapMs = 320)
        val segmenter = SpeechSegmenter("s", profile)
        var counter = 1
        var first: SpeechSegment? = null
        while (first == null) {
            val sampleValue = (counter++).toShort()
            first = segmenter.accept(ShortArray(512) { sampleValue }, true).firstOrNull { it.isFinal }
        }
        assertTrue(first.forcedCut)

        val nextValue = (counter++).toShort()
        segmenter.accept(ShortArray(512) { nextValue }, true)
        val second = requireNotNull(segmenter.flush())
        assertEquals(first.endTimestampMs - 320L, second.startTimestampMs)
        assertEquals(5120 + 512, second.samples.size)
        // First 5120 samples match the tail of the first segment; last 512 samples are new audio.
        assertTrue(
            first.samples.sliceArray((first.samples.size - 5120) until first.samples.size)
                .contentEquals(second.samples.sliceArray(0 until 5120))
        )
        assertTrue(second.samples.drop(5120).all { it == nextValue })
    }

    @Test
    fun forcedCutOverlapIsDiscardedWhenSilenceFollows() {
        val profile = SegmentationProfile(retainShortContinuation = true, forcedCutOverlapMs = 320)
        val segmenter = SpeechSegmenter("s", profile)
        val frame = ShortArray(512) { 42 }
        var cut = false
        while (!cut) cut = segmenter.accept(frame, true).any { it.forcedCut }
        segmenter.accept(ShortArray(512), false)
        assertNull(segmenter.flush())
    }

    @Test
    fun conditionProfilesAdaptToNoisyAndQuietEnvironments() {
        val quiet = SegmentationProfile.forCondition(Language.DUTCH, noisyEnvironment = false)
        val noisy = SegmentationProfile.forCondition(Language.DUTCH, noisyEnvironment = true)
        assertTrue(noisy.threshold > quiet.threshold)
        assertTrue(noisy.minSpeechMs > quiet.minSpeechMs)
        assertEquals(AppConfig.VAD_FORCED_CUT_OVERLAP_MS, quiet.forcedCutOverlapMs)
        assertEquals(AppConfig.VAD_FORCED_CUT_OVERLAP_MS, noisy.forcedCutOverlapMs)
        assertEquals(640, noisy.minSilenceMs)
    }
}
