package com.livecaption.app

import com.livecaption.app.core.ReleaseReadiness
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleaseReadinessTest {

    @Test
    fun hardwareRowsAreBlockedWhenNoPhysicalDeviceEvidenceExists() {
        val evidence = ReleaseReadiness(emptyMap())

        assertTrue(evidence.isBlocked("connection.pair"))
        assertTrue(evidence.isBlocked("audio.continuous"))
        assertTrue(evidence.isBlocked("display.readability"))
        assertTrue(evidence.isBlocked("performance.session30m"))
    }

    @Test
    fun softwareRowsCanPassWithoutHardwareEvidence() {
        val evidence = ReleaseReadiness(
            mapOf(
                "release.unit_suite" to true,
                "release.release_build" to true,
                "release.native_packaging" to true
            )
        )

        assertTrue(evidence.isPassed("release.unit_suite"))
        assertTrue(evidence.isPassed("release.release_build"))
        assertTrue(evidence.isPassed("release.native_packaging"))
        assertFalse(evidence.isBlocked("release.unit_suite"))
        assertFalse(evidence.isReadyForDistribution())
    }

    @Test
    fun unknownAcceptanceRowIsBlocked() {
        val evidence = ReleaseReadiness(mapOf("unknown.row" to true))

        assertTrue(evidence.isBlocked("unknown.row"))
    }

    @Test
    fun distributionRequiresEveryHardwareAndSoftwareRow() {
        val allPassed = ReleaseReadiness.ALL_ROWS.associateWith { true }

        assertTrue(ReleaseReadiness(allPassed).isReadyForDistribution())
        assertFalse(ReleaseReadiness(allPassed - "privacy.vendor_network_trace")
            .isReadyForDistribution())
    }

    @Test
    fun evidenceMatrixCoversEveryRowAndKeepsPhysicalChecksBlocked() {
        val file = sequenceOf(
            File("docs/phase6-evidence.tsv"),
            File("../docs/phase6-evidence.tsv")
        ).first { it.isFile }
        val entries = file.readLines().drop(1).map { line ->
            line.split('\t', limit = 3).also { assertEquals(3, it.size) }
        }
        val statuses = entries.associate { it[0] to it[1] }

        assertEquals(entries.size, statuses.size)
        assertEquals(ReleaseReadiness.ALL_ROWS, statuses.keys)
        assertTrue(entries.all { it[1] in setOf("PASS", "BLOCKED") && it[2].isNotBlank() })
        assertTrue(ReleaseReadiness.HARDWARE_ROWS.all { statuses[it] == "BLOCKED" })
        assertFalse(ReleaseReadiness(statuses.mapValues { it.value == "PASS" })
            .isReadyForDistribution())
    }
}
