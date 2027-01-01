package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.AudioFrame

/** Frames a continuous 16 kHz mono stream without padding individual SDK chunks. */
class Pcm16FrameAssembler {
    private val pending = ShortArray(AppConfig.FRAME_SAMPLES)
    private var filled = 0
    private var emittedSamples = 0L
    private var lastCaptureNanos = 0L

    fun append(samples: ShortArray, chunkEndNanos: Long): List<AudioFrame> {
        val frames = mutableListOf<AudioFrame>()
        var offset = 0
        lastCaptureNanos = chunkEndNanos
        while (offset < samples.size) {
            val count = minOf(pending.size - filled, samples.size - offset)
            samples.copyInto(pending, filled, offset, offset + count)
            offset += count
            filled += count
            if (filled == pending.size) {
                val remainingNanos = (samples.size - offset) * 1_000_000_000L / AppConfig.SAMPLE_RATE_HZ
                frames += frame(pending.copyOf(), (chunkEndNanos - remainingNanos).coerceAtLeast(0L))
                filled = 0
            }
        }
        return frames
    }

    fun flush(): AudioFrame? {
        if (filled == 0) return null
        val result = frame(pending.copyOf(filled), lastCaptureNanos)
        filled = 0
        return result
    }

    private fun frame(samples: ShortArray, capturedNanos: Long): AudioFrame {
        emittedSamples += samples.size
        return AudioFrame(AppConfig.SAMPLE_RATE_HZ, samples,
            emittedSamples * 1_000L / AppConfig.SAMPLE_RATE_HZ,
            AudioFrame.computeRms(samples), capturedNanos)
    }
}
