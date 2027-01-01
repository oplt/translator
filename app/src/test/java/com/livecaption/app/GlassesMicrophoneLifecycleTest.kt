package com.livecaption.app

import com.livecaption.app.data.glasses.fake.FakeGlassesAdapter
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesMicrophoneLifecycleTest {
    @Test
    fun unexpectedDisconnectRequiresExplicitPhoneFallback() = runTest {
        val lifecycle = GlassesLifecycle(FakeGlassesAdapter())
        lifecycle.connect()
        lifecycle.selectGlasses()

        lifecycle.reportDisconnected()
        lifecycle.setSessionActive(false)

        assertEquals(GlassesInputSource.GLASSES, lifecycle.state.value.inputSource)
        assertFalse(lifecycle.canStartCapture())
        assertTrue(lifecycle.selectPhone())
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
    }

    @Test
    fun explicitPhoneFallbackNeverStartsGlassesAgain() = runTest {
        val lifecycle = GlassesLifecycle(FakeGlassesAdapter())
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.reportDisconnected()
        lifecycle.selectPhone()

        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
        assertTrue(lifecycle.canStartCapture())
    }
}
