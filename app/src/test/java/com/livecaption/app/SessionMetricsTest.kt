package com.livecaption.app

import com.livecaption.app.metrics.SessionMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMetricsTest {
    @Test
    fun summarizesElapsedTimeAndResetsBetweenSessions() {
        var clock = 1_000_000L
        var cpu = 7L
        val lines = mutableListOf<String>()
        val metrics = SessionMetrics({ true }, { lines.add(it) }, { clock }, { cpu })
        metrics.start()
        val start = metrics.now()
        clock += 50_000_000
        metrics.elapsed("decode_ms", start)
        metrics.sample("decode_ms", 1250)
        metrics.count("partial_coalesced", 2)
        cpu += 55
        metrics.finish("first")
        assertTrue("session=first metric=decode_ms count=2 p50=50 p95=1250 max=1250 sum=1300" in lines)
        assertTrue("session=first metric=partial_coalesced total=2" in lines)
        assertTrue("session=first metric=process_cpu_ms total=55" in lines)

        lines.clear()
        metrics.start()
        metrics.finish("second")
        assertEquals(listOf("session=second metric=process_cpu_ms total=0", "session=second complete=1"), lines)
    }

    @Test
    fun disabledMetricsDoNotSampleTheClockOrPublish() {
        val metrics = SessionMetrics({ false }, { error("Unexpected output") }, { error("Clock read") })
        metrics.start()
        assertEquals(0L, metrics.now())
        metrics.count("unused")
        metrics.finish("disabled")
    }
}
