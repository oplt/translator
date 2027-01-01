package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.AudioFrameNormalizer
import com.livecaption.app.data.audio.PcmEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFrameNormalizerTest {

    @Test
    fun bypassesConversionForCompatiblePcm() {
        val samples = ShortArray(AppConfig.FRAME_SAMPLES) { it.toShort() }

        val result = AudioFrameNormalizer.normalize(
            samples = samples,
            sourceSampleRateHz = AppConfig.SAMPLE_RATE_HZ,
            sourceChannelCount = 1,
            timestampMs = 20L
        )

        assertEquals(1, result.size)
        assertEquals(20L, result.single().timestampMs)
        assertTrue(result.single().samples.contentEquals(samples))
    }

    @Test
    fun convertsStereo48kPcmToMono16kFrames() {
        val stereo48k = buildList {
            repeat(960) { index ->
                add(index.toShort())
                add(index.toShort())
            }
        }.toShortArray()

        val result = AudioFrameNormalizer.normalize(
            samples = stereo48k,
            sourceSampleRateHz = 48_000,
            sourceChannelCount = 2,
            timestampMs = 40L
        )

        assertTrue(result.isNotEmpty())
        assertTrue(result.all { it.sampleRateHz == AppConfig.SAMPLE_RATE_HZ })
        assertTrue(result.all { it.samples.size == AppConfig.FRAME_SAMPLES })
        assertTrue(result.last().timestampMs >= 40L)
    }

    @Test
    fun rejectsUnsupportedChannelCountAndRejectsEmptyFrames() {
        assertTrue(runCatching {
            AudioFrameNormalizer.normalize(
                samples = ShortArray(320),
                sourceSampleRateHz = 16_000,
                sourceChannelCount = 3,
                timestampMs = 0L
            )
        }.isFailure)

        assertTrue(runCatching {
            AudioFrameNormalizer.normalize(
                samples = shortArrayOf(),
                sourceSampleRateHz = 16_000,
                sourceChannelCount = 1,
                timestampMs = 0L
            )
        }.isFailure)
    }

    @Test
    fun padsAShortCompatibleFrameToOneVADFrame() {
        val result = AudioFrameNormalizer.normalize(
            samples = ShortArray(160) { 1000 },
            sourceSampleRateHz = AppConfig.SAMPLE_RATE_HZ,
            sourceChannelCount = 1,
            encoding = PcmEncoding.PCM16_LE,
            timestampMs = 200L
        )

        assertEquals(1, result.size)
        assertEquals(AppConfig.FRAME_SAMPLES, result.single().samples.size)
        assertTrue(result.single().samples.take(160).all { it.toInt() == 1000 })
        assertTrue(result.single().samples.drop(160).all { it.toInt() == 0 })
    }

    @Test
    fun detectsAFrameGapAndDoesNotMislabelNormalSpacing() {
        assertTrue(AudioFrameNormalizer.isMissingFrame(20L, 100L))
        assertTrue(!AudioFrameNormalizer.isMissingFrame(20L, 40L))
        assertEquals(
            80_000_000L,
            AudioFrameNormalizer.captureNanosForFrame(
                chunkCapturedNanos = 100_000_000L,
                frameIndex = 1,
                frameCount = 3
            )
        )
    }
}
