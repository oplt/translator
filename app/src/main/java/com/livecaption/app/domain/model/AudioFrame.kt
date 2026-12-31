package com.livecaption.app.domain.model

/**
 * PCM16 audio frame with owned sample buffer.
 *
 * Buffer ownership: The [samples] array is owned by this frame.
 * Producers must not retain a reference to the array after constructing the frame.
 * Consumers must not mutate the array. Copy semantics apply at construction boundaries.
 */
data class AudioFrame(
    val sampleRateHz: Int,
    val samples: ShortArray,
    val timestampMs: Long,
    val rmsLevel: Float,
    val capturedNanos: Long = 0
) {
    /**
     * Normalized RMS level in [0.0, 1.0].
     * Computed from PCM16 samples.
     */
    companion object {
        fun computeRms(samples: ShortArray): Float {
            if (samples.isEmpty()) return 0f
            var sum = 0.0
            for (s in samples) {
                val normalized = s / 32768.0
                sum += normalized * normalized
            }
            val rms = kotlin.math.sqrt(sum / samples.size)
            return rms.coerceIn(0.0, 1.0).toFloat()
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioFrame) return false
        return sampleRateHz == other.sampleRateHz &&
            samples.contentEquals(other.samples) &&
            timestampMs == other.timestampMs &&
            rmsLevel == other.rmsLevel
    }

    override fun hashCode(): Int {
        var result = sampleRateHz
        result = 31 * result + samples.contentHashCode()
        result = 31 * result + timestampMs.hashCode()
        result = 31 * result + rmsLevel.hashCode()
        return result
    }
}