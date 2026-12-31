package com.livecaption.app.service

import com.livecaption.app.core.AppConfig

/** A single recognition worker updates the cadence read by the VAD worker. */
class PartialDecodePacer(private val baseMs: Int = AppConfig.PARTIAL_DECODE_INTERVAL_MS) {
    @Volatile private var partialInFlight = false
    @Volatile private var intervalMs = baseMs
    private var queueAgeMs = 0L

    fun intervalForSnapshot(): Int? = if (partialInFlight) null else intervalMs

    fun reset() {
        partialInFlight = false
        intervalMs = baseMs
        queueAgeMs = 0L
    }

    internal fun dequeued(ageNanos: Long) {
        queueAgeMs = ageNanos / 1_000_000L
    }

    internal fun begin(partial: Boolean) {
        partialInFlight = partial
    }

    internal fun end(requestNanos: Long) {
        val requestMs = requestNanos / 1_000_000L
        val observedMs = (requestMs + requestMs / 4 + queueAgeMs)
            .coerceIn(baseMs.toLong(), AppConfig.MAX_PARTIAL_DECODE_INTERVAL_MS.toLong()).toInt()
        // Back off immediately, then recover gradually once inference catches up.
        intervalMs = maxOf(observedMs, (3 * intervalMs + observedMs) / 4)
        partialInFlight = false
    }
}
