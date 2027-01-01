package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.Pcm16StreamNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Pcm16StreamNormalizerTest {
    @Test
    fun compatibleChunksDoNotInsertSilenceAtBoundaries() {
        val normalizer = Pcm16StreamNormalizer()
        assertTrue(normalizer.append(ShortArray(160) { 1_000 }, 16_000, 1, 1_000_000_000L).isEmpty())

        val frames = normalizer.append(ShortArray(160) { 2_000 }, 16_000, 1, 1_010_000_000L)

        assertEquals(1, frames.size)
        assertEquals(20L, frames.single().timestampMs)
        assertEquals(AppConfig.FRAME_SAMPLES, frames.single().samples.size)
        assertTrue(frames.single().samples.take(160).all { it.toInt() == 1_000 })
        assertTrue(frames.single().samples.drop(160).all { it.toInt() == 2_000 })
        assertTrue(frames.single().rmsLevel > 0f)
        assertTrue(frames.single().capturedNanos > 0L)
        assertTrue(normalizer.flush().isEmpty())
    }

    @Test
    fun stereo48kConversionKeepsSamplesAndTimestampsAcrossChunks() {
        val source = ShortArray(1_920 * 2) { index -> (index / 2).toShort() }
        val normalizer = Pcm16StreamNormalizer()
        val frames = normalizer.append(source.copyOfRange(0, 202), 48_000, 2, 1_000_000_000L) +
            normalizer.append(source.copyOfRange(202, source.size), 48_000, 2, 1_040_000_000L) +
            normalizer.flush()

        assertEquals(listOf(20L, 40L), frames.map { it.timestampMs })
        assertEquals(640, frames.sumOf { it.samples.size })
        val output = frames.flatMap { it.samples.toList() }
        assertTrue(output.indices.all { output[it] == (it * 3).toShort() })
    }

    @Test
    fun resamplingIsIndependentOfSdkChunkSize() {
        val input = ShortArray(882) { (it * 20).toShort() }
        val whole = Pcm16StreamNormalizer().run {
            append(input, 44_100, 1, 1_000_000_000L) + flush()
        }
        val split = Pcm16StreamNormalizer().run {
            append(input.copyOfRange(0, 317), 44_100, 1, 990_000_000L) +
                append(input.copyOfRange(317, input.size), 44_100, 1, 1_000_000_000L) + flush()
        }

        assertEquals(whole.map { it.timestampMs }, split.map { it.timestampMs })
        assertTrue(whole.flatMap { it.samples.toList() } == split.flatMap { it.samples.toList() })
    }

    @Test
    fun upsamplingFlushesLastFractionalSample() {
        val normalizer = Pcm16StreamNormalizer()
        val frames = normalizer.append(ShortArray(160) { it.toShort() }, 8_000, 1, 1_000_000_000L) +
            normalizer.flush()

        assertEquals(1, frames.size)
        assertEquals(320, frames.single().samples.size)
        assertEquals(159, frames.single().samples.last().toInt())
    }

    @Test
    fun invalidChannelsAndMidstreamFormatChangesFail() {
        val normalizer = Pcm16StreamNormalizer()
        assertTrue(runCatching { normalizer.append(shortArrayOf(1), 16_000, 2, 1L) }.isFailure)
        normalizer.append(shortArrayOf(1), 16_000, 1, 1L)
        assertTrue(runCatching { normalizer.append(shortArrayOf(1), 48_000, 1, 2L) }.isFailure)
        assertTrue(runCatching { normalizer.append(shortArrayOf(1, 2), 16_000, 2, 2L) }.isFailure)
    }
}
