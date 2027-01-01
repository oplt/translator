package com.livecaption.app.core

class ReleaseReadiness(
    private val evidence: Map<String, Boolean>
) {
    fun isPassed(row: String): Boolean = row in ALL_ROWS && evidence[row] == true

    fun isBlocked(row: String): Boolean =
        !isPassed(row)

    fun isReadyForDistribution(): Boolean = ALL_ROWS.all(::isPassed)

    companion object {
        val SOFTWARE_ROWS = setOf(
            "release.unit_suite",
            "release.release_build",
            "release.native_packaging",
            "release.manifest",
            "release.signing_config"
        )

        val HARDWARE_ROWS = setOf(
            "connection.pair",
            "connection.reconnect",
            "connection.out_of_range",
            "connection.battery_depletion",
            "connection.bluetooth_off",
            "connection.firmware_mismatch",
            "audio.quiet",
            "audio.noisy",
            "audio.continuous",
            "audio.speaker_changes",
            "audio.missing_frames",
            "audio.phone_fallback",
            "display.long_phrases",
            "display.unicode",
            "display.partial_revisions",
            "display.translation_failure",
            "display.clearing",
            "display.readability",
            "lifecycle.lock_screen",
            "lifecycle.background",
            "lifecycle.phone_call",
            "lifecycle.permission_revocation",
            "lifecycle.pause",
            "lifecycle.stop",
            "lifecycle.process_death",
            "lifecycle.service_cleanup",
            "privacy.airplane_mode",
            "privacy.vendor_network_trace",
            "privacy.persistence",
            "performance.session30m",
            "performance.battery",
            "performance.heat",
            "performance.memory",
            "performance.queue_age",
            "performance.dropped_frames",
            "performance.latency_percentiles",
            "release.native_compatibility",
            "release.signed_core_tests"
        )

        val ALL_ROWS: Set<String> = HARDWARE_ROWS + SOFTWARE_ROWS
    }
}
