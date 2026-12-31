package com.livecaption.app.domain.model

/**
 * Bounded speech segment with stable ID and revision.
 * PCM samples are owned by this segment.
 */
data class SpeechSegment(
    val sessionId: String,
    val segmentId: String,
    val revision: Int,
    val samples: ShortArray,
    val startTimestampMs: Long,
    val endTimestampMs: Long,
    val isFinal: Boolean,
    val speechStartedNanos: Long = 0,
    val endpointNanos: Long = 0,
    val forcedCut: Boolean = false
) {
    val durationMs: Long get() = endTimestampMs - startTimestampMs

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpeechSegment) return false
        return sessionId == other.sessionId &&
                segmentId == other.segmentId &&
                revision == other.revision &&
                samples.contentEquals(other.samples) &&
                startTimestampMs == other.startTimestampMs &&
                endTimestampMs == other.endTimestampMs &&
                isFinal == other.isFinal
    }

    override fun hashCode(): Int {
        var result = sessionId.hashCode()
        result = 31 * result + segmentId.hashCode()
        result = 31 * result + revision
        result = 31 * result + samples.contentHashCode()
        result = 31 * result + startTimestampMs.hashCode()
        result = 31 * result + endTimestampMs.hashCode()
        result = 31 * result + isFinal.hashCode()
        return result
    }
}