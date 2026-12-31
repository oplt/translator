package com.livecaption.app.metrics

/** Local aggregates containing only numeric measurements, with bounded memory per session. */
class SessionMetrics(
    private val enabled: () -> Boolean,
    private val publish: (String) -> Unit,
    private val clock: () -> Long = System::nanoTime,
    private val cpuMillis: () -> Long = { 0 }
) {
    private val distributions = linkedMapOf<String, Distribution>()
    private val counters = linkedMapOf<String, Long>()
    @Volatile private var active = false
    private var cpuStart = 0L

    @Synchronized
    fun start() {
        distributions.clear()
        counters.clear()
        active = enabled()
        if (active) cpuStart = cpuMillis()
    }

    fun now(): Long = if (active) clock() else 0L

    fun elapsed(name: String, start: Long, end: Long = now()) {
        if (start != 0L && end >= start) sample(name, (end - start) / 1_000_000)
    }

    fun sample(name: String, value: Long) {
        if (!active) return
        synchronized(this) { distributions.getOrPut(name, ::Distribution).add(value) }
    }

    fun count(name: String, delta: Long = 1) {
        if (!active) return
        synchronized(this) { counters[name] = (counters[name] ?: 0) + delta }
    }

    @Synchronized
    fun finish(sessionId: String) {
        if (!active) return
        active = false
        counters["process_cpu_ms"] = cpuMillis() - cpuStart
        // One short line per series, so logcat cannot truncate a whole session summary.
        distributions.forEach { (name, values) -> publish("session=$sessionId metric=$name ${values.summary()}") }
        counters.forEach { (name, value) -> publish("session=$sessionId metric=$name total=$value") }
        publish("session=$sessionId complete=1")
    }

    private class Distribution {
        private val buckets = LongArray(1591)
        private var count = 0L
        private var max = 0L
        private var total = 0L

        fun add(value: Long) {
            require(value >= 0)
            val index = if (value <= 1000) value else 1000 + (minOf(value, 60_000) - 1000 + 99) / 100
            buckets[index.toInt()]++
            count++
            total += value
            max = maxOf(max, value)
        }

        private fun percentile(percent: Int): Long {
            val rank = (count * percent + 99) / 100
            var seen = 0L
            for ((index, frequency) in buckets.withIndex()) {
                seen += frequency
                if (seen >= rank) return when {
                    index <= 1000 -> index.toLong()
                    index == buckets.lastIndex -> max
                    else -> minOf(max, 1000L + (index - 1000) * 100)
                }
            }
            return max
        }

        fun summary() = "count=$count p50=${percentile(50)} p95=${percentile(95)} max=$max sum=$total"
    }
}
