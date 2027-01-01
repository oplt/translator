package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.SpeechSegment
import java.util.UUID

/** Bounded PCM accumulator. Every revision is a full snapshot of the same utterance. */
class SpeechSegmenter(
    private val sessionId: String,
    private val profile: SegmentationProfile = SegmentationProfile(),
    private val partialIntervalMs: () -> Int? = { AppConfig.PARTIAL_DECODE_INTERVAL_MS },
    private val endsSentence: (String) -> Boolean = { false }
) {
    private val maxSamples = profile.maxSegmentSamples
    private val buffer = ShortArray(maxSamples)
    private val preRoll = ArrayDeque<ShortArray>()
    private var preRollSize = 0
    private var size = 0
    private var speechSamples = 0
    private var silenceSamples = 0
    private var position = 0L
    private var start = 0L
    private var speechStartedNanos = 0L
    private var id = ""
    private var revision = 0
    private var lastPartial = 0
    private var nextWindowContinuesSpeech = false
    private var continuationSilenceSamples = 0
    private var continuesSpeech = false
    private var forcedCutOverlap: ShortArray? = null

    fun accept(samples: ShortArray, speech: Boolean, windowStartNanos: Long = 0, endpointClock: () -> Long = { 0 }): List<SpeechSegment> {
        require(samples.size <= 512)
        val results = mutableListOf<SpeechSegment>()
        if (size == 0 && speech) {
            continuesSpeech = nextWindowContinuesSpeech
            nextWindowContinuesSpeech = false
            continuationSilenceSamples = 0
            id = UUID.randomUUID().toString()
            speechStartedNanos = windowStartNanos
            val overlap = forcedCutOverlap.takeIf { continuesSpeech }
            forcedCutOverlap = null
            start = position - preRollSize - (overlap?.size ?: 0)
            if (overlap != null) {
                overlap.copyInto(buffer, 0)
                size = overlap.size
            }
            preRoll.forEach { it.copyInto(buffer, size); size += it.size }
            if (continuesSpeech) {
                // Wait for new speech after the retained context and pause.
                lastPartial = size
            }
            preRoll.clear()
            preRollSize = 0
        }
        if (size > 0 || speech) {
            samples.copyInto(buffer, size)
            size += samples.size
            if (speech) { speechSamples += samples.size; silenceSamples = 0 }
            else silenceSamples += samples.size
            val confirmed = speechConfirmed()
            val pauseSamples = if (profile.usePartialPunctuation && endsSentence(id)) {
                profile.sentenceSilenceSamples
            } else {
                profile.minSilenceSamples
            }
            val ended = silenceSamples >= pauseSamples
            // Leave room for the next window, so the allocated buffer is never exceeded.
            if (ended || size > maxSamples - 512) {
                val forcedCut = !ended
                if (confirmed) results += snapshot(true, endpointClock(), forcedCut = forcedCut)
                val canContinue = (profile.retainShortContinuation || profile.forcedCutOverlapSamples > 0) &&
                    confirmed && forcedCut
                nextWindowContinuesSpeech = canContinue
                continuationSilenceSamples = if (canContinue) silenceSamples else 0
                forcedCutOverlap = if (canContinue && profile.forcedCutOverlapSamples > 0) {
                    val overlapCount = minOf(size, profile.forcedCutOverlapSamples)
                    buffer.copyOfRange(size - overlapCount, size)
                } else {
                    null
                }
                reset()
            } else if (confirmed && speech) {
                val interval = partialIntervalMs()
                if (interval != null && size - lastPartial >= AppConfig.SAMPLE_RATE_HZ * interval / 1000) {
                    results += snapshot(false)
                    lastPartial = size
                }
            }
        } else {
            preRoll.addLast(samples.copyOf())
            preRollSize += samples.size
            if (nextWindowContinuesSpeech) {
                continuationSilenceSamples += samples.size
                if (continuationSilenceSamples >= profile.minSilenceSamples) {
                    nextWindowContinuesSpeech = false
                    forcedCutOverlap = null
                }
            }
            val maxPreRoll = if (nextWindowContinuesSpeech) profile.minSilenceSamples else profile.preRollSamples
            // Preserve space for the overlap and the first new frame for all supported profiles.
            val preRollLimit = minOf(maxPreRoll, maxSamples - (forcedCutOverlap?.size ?: 0) - 512)
            while (preRollSize > preRollLimit) preRollSize -= preRoll.removeFirst().size
        }
        position += samples.size
        return results
    }

    fun flush(endpointClock: () -> Long = { 0 }): SpeechSegment? {
        val result = if (speechConfirmed())
            snapshot(true, endpointClock()) else null
        reset()
        preRoll.clear()
        preRollSize = 0
        nextWindowContinuesSpeech = false
        continuationSilenceSamples = 0
        forcedCutOverlap = null
        return result
    }

    private fun speechConfirmed() = speechSamples >= profile.minSpeechSamples || (continuesSpeech && speechSamples > 0)

    private fun snapshot(final: Boolean, endpointNanos: Long = 0, forcedCut: Boolean = false) = SpeechSegment(
        sessionId, id, revision++, buffer.copyOf(size),
        start * 1000 / AppConfig.SAMPLE_RATE_HZ,
        (start + size) * 1000 / AppConfig.SAMPLE_RATE_HZ, final, speechStartedNanos, endpointNanos, forcedCut
    )

    private fun reset() {
        size = 0
        continuesSpeech = false
        speechSamples = 0
        silenceSamples = 0
        revision = 0
        lastPartial = 0
    }
}
