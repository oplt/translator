package com.livecaption.app

import com.livecaption.app.data.glasses.GlassesCaptureHealth
import com.livecaption.app.data.glasses.GlassesCaptureHealthIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassesCaptureHealthTest {

    @Test
    fun sequenceGapReportsMissedSpeech() {
        val health = GlassesCaptureHealth(maxQueuedFrames = 4)

        health.observeChunk(sequence = 10, callbackNanos = 1_000_000_000L)
        val issue = health.observeChunk(sequence = 12, callbackNanos = 1_020_000_000L)

        assertEquals(
            GlassesCaptureHealthIssue.SequenceGap(expected = 11, received = 12),
            issue
        )
    }

    @Test
    fun stalledCallbackReportsMissedSpeech() {
        val health = GlassesCaptureHealth(
            maxQueuedFrames = 4,
            stalledCallbackNanos = 500_000_000L
        )

        health.observeChunk(sequence = 1, callbackNanos = 1_000_000_000L)
        val issue = health.checkStalled(callbackNanos = 1_600_000_000L)

        assertEquals(GlassesCaptureHealthIssue.CallbackStalled, issue)
    }

    @Test
    fun queueSaturationDoesNotDropFrames() {
        val health = GlassesCaptureHealth(maxQueuedFrames = 2)

        assertNull(health.reserveFrame())
        assertNull(health.reserveFrame())
        val issue = health.reserveFrame()

        assertEquals(GlassesCaptureHealthIssue.QueueSaturated(maxFrames = 2), issue)
        assertEquals(2, health.queuedFrames)
    }

    @Test
    fun dequeueReducesQueueDepth() {
        val health = GlassesCaptureHealth(maxQueuedFrames = 4)

        health.reserveFrame()
        health.reserveFrame()
        health.dequeueFrame()

        assertEquals(1, health.queuedFrames)
    }
}
