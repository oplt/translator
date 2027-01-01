package com.livecaption.app

import com.xgglass.device.sim.SimulatorGlassesClient
import org.junit.Assert.assertEquals
import org.junit.Test

class XgGlassSdkCompatibilityTest {

    @Test
    fun simulatorClientIsAvailableInKotlinBuild() {
        assertEquals(
            "SimulatorGlassesClient",
            SimulatorGlassesClient::class.java.simpleName
        )
    }
}
