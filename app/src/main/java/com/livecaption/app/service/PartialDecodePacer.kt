package com.livecaption.app.service

import com.livecaption.app.core.AppConfig

/** A single recognition worker updates the cadence read by the VAD worker. */
class PartialDecodePacer(private val baseMs: Int = AppConfig.PARTIAL_DECODE_INTERVAL_MS) {
    @Volatile private var inferenceInFlight = false
    @Volatile private var behind = false
    @Volatile private var intervalMs = baseMs
    @Volatile private var hasFinalBacklog: (() -> Boolean)? = null
    private var queueAgeMs = 0L

    fun intervalForSnapshot(): Int? =
        if (inferenceInFlight || behind || hasFinalBacklog?.invoke() == true) null else intervalMs

    internal fun trackFinalBacklog(check: () -> Boolean) { hasFinalBacklog = check }

    fun reset() {
        inferenceInFlight = false
        behind = false
        intervalMs = baseMs
        queueAgeMs = 0L
        hasFinalBacklog = null
    }

    internal fun dequeued(ageNanos: Long) {
        queueAgeMs = ageNanos / 1_000_000L
    }

    internal fun begin() {
        inferenceInFlight = true
    }

    internal fun end(requestNanos: Long) {
        val requestMs = requestNanos / 1_000_000L
        // Full Whisper snapshots are optional. Reserve inference for complete phrases
        // when even one request exceeds the maximum partial cadence.
        behind = requestMs + queueAgeMs >= AppConfig.MAX_PARTIAL_DECODE_INTERVAL_MS
        val observedMs = (requestMs + requestMs / 4 + queueAgeMs)
            .coerceIn(baseMs.toLong(), AppConfig.MAX_PARTIAL_DECODE_INTERVAL_MS.toLong()).toInt()
        // Back off immediately, then recover gradually once inference catches up.
        intervalMs = maxOf(observedMs, (3 * intervalMs + observedMs) / 4)
        inferenceInFlight = false
    }
}
