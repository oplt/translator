package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.speech.AsrThreadTuner
import org.junit.Assert.assertEquals
import org.junit.Test

class AsrThreadTunerTest {

    @Test
    fun autoModeUsesOneThreadOnLowRamOrDualCore() {
        assertEquals(1, AsrThreadTuner.selectNumThreads(isLowRam = true, availableProcessors = 8))
        assertEquals(1, AsrThreadTuner.selectNumThreads(isLowRam = false, availableProcessors = 2))
    }

    @Test
    fun autoModeDoesNotScaleToAllCoresOnOctaCoreDevices() {
        assertEquals(AppConfig.ASR_NUM_THREADS, AsrThreadTuner.selectNumThreads(isLowRam = false, availableProcessors = 8))
    }

    @Test
    fun explicitOverrideTakesPrecedenceWithinBounds() {
        assertEquals(4, AsrThreadTuner.selectNumThreads(isLowRam = true, availableProcessors = 2, override = 4))
        assertEquals(1, AsrThreadTuner.selectNumThreads(isLowRam = false, availableProcessors = 8, override = 1))
    }
}
