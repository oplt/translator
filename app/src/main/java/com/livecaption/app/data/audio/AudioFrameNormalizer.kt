package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.AudioFrame

enum class PcmEncoding {
    PCM16_LE
}

object AudioFrameNormalizer {

    fun normalize(
        samples: ShortArray,
        sourceSampleRateHz: Int,
        sourceChannelCount: Int,
        encoding: PcmEncoding = PcmEncoding.PCM16_LE,
        timestampMs: Long
    ): List<AudioFrame> {
        require(encoding == PcmEncoding.PCM16_LE) { "Only PCM16 little-endian input is supported" }
        val stream = Pcm16StreamNormalizer()
        val frames = stream.append(samples, sourceSampleRateHz, sourceChannelCount, 0L) + stream.flush()
        return frames.mapIndexed { index, frame ->
            val frameSamples = frame.samples.copyOf(AppConfig.FRAME_SAMPLES)
            AudioFrame(
                sampleRateHz = AppConfig.SAMPLE_RATE_HZ,
                samples = frameSamples,
                timestampMs = timestampMs + index * AppConfig.FRAME_DURATION_MS,
                rmsLevel = AudioFrame.computeRms(frameSamples)
            )
        }
    }

    fun isMissingFrame(previousTimestampMs: Long, currentTimestampMs: Long): Boolean =
        previousTimestampMs >= 0L &&
            currentTimestampMs > previousTimestampMs + AppConfig.FRAME_DURATION_MS

    fun captureNanosForFrame(
        chunkCapturedNanos: Long,
        frameIndex: Int,
        frameCount: Int
    ): Long {
        require(frameIndex >= 0 && frameIndex < frameCount) { "Invalid frame index" }
        val framesAfterStart = frameCount - frameIndex - 1
        val startOffset = (framesAfterStart * AppConfig.FRAME_DURATION_MS).coerceAtLeast(0)
        val startNanos = chunkCapturedNanos - startOffset * 1_000_000L
        return startNanos
    }

}
