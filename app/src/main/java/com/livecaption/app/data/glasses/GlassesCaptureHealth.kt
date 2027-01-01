package com.livecaption.app.data.glasses

sealed interface GlassesCaptureHealthIssue {
    data class SequenceGap(val expected: Long, val received: Long) : GlassesCaptureHealthIssue
    data object CallbackStalled : GlassesCaptureHealthIssue
    data class QueueSaturated(val maxFrames: Int) : GlassesCaptureHealthIssue
}

class GlassesCaptureHealth(
    val maxQueuedFrames: Int,
    val stalledCallbackNanos: Long = 1_500_000_000L
) {
    @Volatile
    var queuedFrames: Int = 0
        private set

    private var previousSequence: Long? = null
    private var lastCallbackNanos: Long? = null

    @Synchronized
    fun reset() {
        queuedFrames = 0
        previousSequence = null
        lastCallbackNanos = null
    }

    @Synchronized
    fun observeChunk(sequence: Long, callbackNanos: Long): GlassesCaptureHealthIssue? {
        val gap = previousSequence?.let { previous ->
            val expected = previous + 1L
            if (sequence != expected) {
                GlassesCaptureHealthIssue.SequenceGap(expected, sequence)
            } else null
        }
        previousSequence = sequence
        lastCallbackNanos = callbackNanos
        return gap
    }

    @Synchronized
    fun checkStalled(callbackNanos: Long): GlassesCaptureHealthIssue? {
        val last = lastCallbackNanos ?: return null
        return if (callbackNanos - last >= stalledCallbackNanos)
            GlassesCaptureHealthIssue.CallbackStalled
        else null
    }

    @Synchronized
    fun reserveFrame(): GlassesCaptureHealthIssue? {
        if (queuedFrames >= maxQueuedFrames) {
            return GlassesCaptureHealthIssue.QueueSaturated(maxQueuedFrames)
        }
        queuedFrames++
        return null
    }

    @Synchronized
    fun dequeueFrame() {
        queuedFrames = (queuedFrames - 1).coerceAtLeast(0)
    }
}
