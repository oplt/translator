package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.AudioFrame
import kotlin.math.roundToInt

/** Converts a continuous mono/stereo PCM16 stream without padding SDK chunks. */
class Pcm16StreamNormalizer {
    private val frames = Pcm16FrameAssembler()
    private var sampleRateHz: Int? = null
    private var channelCount: Int? = null
    private var sourceSamples = 0L
    private var outputSamples = 0L
    private var previousSample = 0.toShort()
    private var lastCaptureNanos = 0L

    fun append(
        samples: ShortArray,
        sourceSampleRateHz: Int,
        sourceChannelCount: Int,
        chunkEndNanos: Long
    ): List<AudioFrame> {
        require(samples.isNotEmpty()) { "Audio chunk must not be empty" }
        require(sourceSampleRateHz > 0) { "Source sample rate must be positive" }
        require(sourceChannelCount in 1..2) { "Only mono and stereo PCM16 are supported" }
        require(samples.size % sourceChannelCount == 0) { "Incomplete PCM16 channel pair" }
        require(sampleRateHz == null || sampleRateHz == sourceSampleRateHz) {
            "Audio sample rate changed during capture"
        }
        require(channelCount == null || channelCount == sourceChannelCount) {
            "Audio channel count changed during capture"
        }
        sampleRateHz = sourceSampleRateHz
        channelCount = sourceChannelCount
        lastCaptureNanos = chunkEndNanos

        val mono = if (sourceChannelCount == 1) samples else ShortArray(samples.size / 2) { i ->
            ((samples[2 * i].toInt() + samples[2 * i + 1].toInt()) / 2).toShort()
        }
        if (sourceSampleRateHz == AppConfig.SAMPLE_RATE_HZ) return frames.append(mono, chunkEndNanos)
        return frames.append(resample(mono, sourceSampleRateHz), chunkEndNanos)
    }

    fun flush(): List<AudioFrame> {
        val result = mutableListOf<AudioFrame>()
        val rate = sampleRateHz
        if (rate != null && rate != AppConfig.SAMPLE_RATE_HZ && sourceSamples > 0) {
            val expected = sourceSamples * AppConfig.SAMPLE_RATE_HZ / rate
            val tail = (expected - outputSamples).toInt().coerceAtLeast(0)
            if (tail > 0) {
                result += frames.append(ShortArray(tail) { previousSample }, lastCaptureNanos)
                outputSamples += tail
            }
        }
        frames.flush()?.let(result::add)
        return result
    }

    private fun resample(mono: ShortArray, rate: Int): ShortArray {
        val estimate = (mono.size.toLong() * AppConfig.SAMPLE_RATE_HZ / rate + 3)
        require(estimate <= Int.MAX_VALUE) { "Audio chunk is too large" }
        var result = ShortArray(estimate.toInt())
        var count = 0
        for (sample in mono) {
            val sourceIndex = sourceSamples++
            while (outputSamples * rate <= sourceIndex * AppConfig.SAMPLE_RATE_HZ) {
                val position = outputSamples * rate
                val left = position / AppConfig.SAMPLE_RATE_HZ
                val fraction = (position % AppConfig.SAMPLE_RATE_HZ).toDouble() /
                    AppConfig.SAMPLE_RATE_HZ
                val value = if (left == sourceIndex) sample else
                    (previousSample * (1.0 - fraction) + sample * fraction)
                        .roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                if (count == result.size) result = result.copyOf(result.size * 2)
                result[count++] = value
                outputSamples++
            }
            previousSample = sample
        }
        return result.copyOf(count)
    }
}
