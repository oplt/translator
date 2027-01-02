package com.livecaption.app

import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.repository.DataStoreSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassesTimingSettingsTest {
    @Test
    fun lensTimingSettingsPersistThroughBothUpdatePaths() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = DataStoreSettingsRepository(context)
        val original = repository.settings.first()
        try {
            repository.updateSettings(original.copy(
                glassesUpdateIntervalMs = 240,
                glassesFinalHoldMs = 2_000
            ))
            assertEquals(240, repository.settings.first().glassesUpdateIntervalMs)
            assertEquals(2_000, repository.settings.first().glassesFinalHoldMs)

            repository.update {
                it.copy(glassesUpdateIntervalMs = 80, glassesFinalHoldMs = 400)
            }
            assertEquals(80, repository.settings.first().glassesUpdateIntervalMs)
            assertEquals(400, repository.settings.first().glassesFinalHoldMs)
        } finally {
            repository.updateSettings(original)
        }
    }
}
