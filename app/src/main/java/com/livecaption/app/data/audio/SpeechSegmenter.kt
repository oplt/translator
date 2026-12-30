package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.SpeechSegment
import java.util.UUID

/** Bounded PCM accumulator. Every revision is a full snapshot of the same utterance. */
class SpeechSegmenter(private val sessionId: String) {
    private val maxSamples = AppConfig.SAMPLE_RATE_HZ * AppConfig.MAX_SEGMENT_DURATION_MS / 1000
    private val buffer = ShortArray(maxSamples)
    private val preRoll = ArrayDeque<ShortArray>()
    private var preRollSize = 0
    private var size = 0
    private var speechSamples = 0
    private var silenceSamples = 0
    private var position = 0L
    private var start = 0L
    private var id = ""
    private var revision = 0
    private var lastPartial = 0

    fun accept(samples: ShortArray, speech: Boolean): List<SpeechSegment> {
        require(samples.size <= 512)
        val results = mutableListOf<SpeechSegment>()
        if (size == 0 && speech) {
            id = UUID.randomUUID().toString()
            start = position - preRollSize
            preRoll.forEach { it.copyInto(buffer, size); size += it.size }
            preRoll.clear()
            preRollSize = 0
        }
        if (size > 0 || speech) {
            samples.copyInto(buffer, size)
            size += samples.size
            if (speech) { speechSamples += samples.size; silenceSamples = 0 }
            else silenceSamples += samples.size
            val confirmed = speechSamples >= AppConfig.SAMPLE_RATE_HZ * AppConfig.VAD_MIN_SPEECH_DURATION_MS / 1000
            val ended = silenceSamples >= AppConfig.SAMPLE_RATE_HZ * AppConfig.VAD_MIN_SILENCE_DURATION_MS / 1000
            // Leave room for the next window, so the allocated buffer is never exceeded.
            if (ended || size > maxSamples - 512) {
                if (confirmed) results += snapshot(true)
                reset()
            } else if (confirmed && size - lastPartial >=
                AppConfig.SAMPLE_RATE_HZ * AppConfig.PARTIAL_DECODE_INTERVAL_MS / 1000) {
                results += snapshot(false)
                lastPartial = size
            }
        } else {
            preRoll.addLast(samples.copyOf())
            preRollSize += samples.size
            val maxPreRoll = AppConfig.PRE_ROLL_FRAMES * AppConfig.FRAME_SAMPLES
            while (preRollSize > maxPreRoll) preRollSize -= preRoll.removeFirst().size
        }
        position += samples.size
        return results
    }

    fun flush(): SpeechSegment? {
        val result = if (speechSamples >= AppConfig.SAMPLE_RATE_HZ * AppConfig.VAD_MIN_SPEECH_DURATION_MS / 1000)
            snapshot(true) else null
        reset()
        preRoll.clear()
        preRollSize = 0
        return result
    }

    private fun snapshot(final: Boolean) = SpeechSegment(
        sessionId, id, revision++, buffer.copyOf(size),
        start * 1000 / AppConfig.SAMPLE_RATE_HZ,
        (start + size) * 1000 / AppConfig.SAMPLE_RATE_HZ, final
    )

    private fun reset() {
        size = 0
        speechSamples = 0
        silenceSamples = 0
        revision = 0
        lastPartial = 0
    }
}
