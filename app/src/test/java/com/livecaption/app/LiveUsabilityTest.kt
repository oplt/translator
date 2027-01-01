package com.livecaption.app

import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.service.ProcessingDelayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUsabilityTest {

    @Test
    fun processingDelayedOnlyAboveQueueThreshold() {
        assertFalse(ProcessingDelayState.isDelayed(queueAgeMs = 900, recognitionMs = 900))
        assertTrue(ProcessingDelayState.isDelayed(queueAgeMs = 2_500, recognitionMs = 900))
        assertTrue(ProcessingDelayState.isDelayed(queueAgeMs = 900, recognitionMs = 2_500))
    }

    @Test
    fun DutchNoisyProfileUsesStableEndpointing() {
        val profile = SegmentationProfile.forCondition(
            language = com.livecaption.app.domain.model.Language.DUTCH,
            noisyEnvironment = true
        )

        assertEquals(0.6f, profile.threshold)
        assertEquals(300, profile.minSpeechMs)
        assertEquals(640, profile.minSilenceMs)
        assertTrue(profile.retainShortContinuation)
    }

    @Test
    fun latencyThresholdsMatchEngineeringTargets() {
        assertTrue(ProcessingDelayState.SOURCE_CAPTION_DELAY_MS >= 2_000)
        assertTrue(ProcessingDelayState.TRANSLATION_DELAY_MS >= 3_000)
    }
}
