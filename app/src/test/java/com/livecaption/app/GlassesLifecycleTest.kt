package com.livecaption.app

import com.livecaption.app.data.glasses.fake.FakeGlassesAdapter
import com.livecaption.app.domain.glasses.GlassesLifecycle
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycleState
import com.livecaption.app.domain.glasses.GlassesConnection
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@kotlinx.coroutines.ExperimentalCoroutinesApi
class GlassesLifecycleTest {

    @Test
    fun connectDoesNotStartCaptureAndKeepsPhoneSelected() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)
        assertFalse(lifecycle.state.value.microphoneAvailable)
        assertFalse(lifecycle.state.value.displayAvailable)

        val result = lifecycle.connect()

        assertTrue(result.isSuccess)
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
        assertEquals(GlassesLifecycleState.Connected, lifecycle.state.value.connection)
        assertFalse(lifecycle.state.value.sessionActive)
        assertTrue(lifecycle.state.value.microphoneAvailable)
        assertTrue(lifecycle.state.value.displayAvailable)
    }

    @Test
    fun successfulConnectResultWithoutLiveConnectionDoesNotOfferCapture() = runTest {
        val adapter = object : GlassesConnection by FakeGlassesAdapter() {
            override suspend fun connect(): Result<Unit> = Result.success(Unit)
        }
        val lifecycle = GlassesLifecycle(adapter)

        assertTrue(lifecycle.connect().isFailure)
        assertEquals(GlassesLifecycleState.Error, lifecycle.state.value.connection)
        assertFalse(lifecycle.state.value.microphoneAvailable)
        assertFalse(lifecycle.selectGlasses())
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
    }

    @Test
    fun replacingAdapterRestoresPhoneSelection() = runTest {
        val first = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(first)
        lifecycle.connect()
        lifecycle.selectGlasses()

        lifecycle.replaceConnection(FakeGlassesAdapter())

        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
        assertEquals(GlassesLifecycleState.Disconnected, lifecycle.state.value.connection)
    }

    @Test
    fun captureCanStartOnlyForPhoneOrConnectedGlassesMic() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)

        assertTrue(lifecycle.canStartCapture())
        lifecycle.connect()
        lifecycle.selectGlasses()
        assertTrue(lifecycle.canStartCapture())

        lifecycle.reportDisconnected()
        assertFalse(lifecycle.canStartCapture())
    }

    @Test
    fun unexpectedDisconnectRequestsCaptureStop() = runTest {
        val adapter = FakeGlassesAdapter()
        var stopRequests = 0
        val lifecycle = GlassesLifecycle(
            adapter,
            onCaptureStopRequested = { stopRequests++ }
        )
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        lifecycle.reportDisconnected()

        assertEquals(1, stopRequests)
        assertTrue(lifecycle.state.value.sessionActive)
        assertFalse(lifecycle.canStartCapture())
    }

    @Test
    fun liveAdapterDisconnectBlocksCaptureEvenBeforeObserverUpdate() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)
        lifecycle.connect()
        lifecycle.selectGlasses()

        adapter.disconnect()

        assertFalse(lifecycle.canStartCapture())
        assertFalse(lifecycle.selectGlasses())
        lifecycle.reportDisconnected()
        assertFalse(lifecycle.state.value.microphoneAvailable)
        assertFalse(lifecycle.state.value.displayAvailable)
    }

    @Test
    fun adapterErrorRequestsCaptureStop() = runTest {
        val adapter = FakeGlassesAdapter()
        var stopRequests = 0
        val lifecycle = GlassesLifecycle(
            adapter,
            onCaptureStopRequested = { stopRequests++ }
        )
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        lifecycle.reportAdapterError("Firmware incompatible")

        assertEquals(1, stopRequests)
        assertTrue(lifecycle.state.value.sessionActive)
    }

    @Test
    fun selectingGlassesRequiresAnEstablishedConnection() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)

        lifecycle.selectGlasses()
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)

        lifecycle.connect()
        lifecycle.selectGlasses()
        assertEquals(GlassesInputSource.GLASSES, lifecycle.state.value.inputSource)
    }

    @Test
    fun disconnectRestoresPhoneAndClearsSessionCapture() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        val blocked = lifecycle.disconnect()
        assertTrue(blocked.isFailure)
        assertEquals(GlassesInputSource.GLASSES, lifecycle.state.value.inputSource)

        lifecycle.setSessionActive(false)
        lifecycle.disconnect()
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
        assertFalse(lifecycle.state.value.sessionActive)
        assertEquals(GlassesLifecycleState.Disconnected, lifecycle.state.value.connection)
    }

    @Test
    fun permissionOrAdapterFailureNeverStartsCapture() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)

        lifecycle.reportPermissionDenied("Nearby devices permission denied")

        assertTrue(lifecycle.state.value.status.contains("permission"))
        assertFalse(lifecycle.state.value.sessionActive)
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
    }

    @Test
    fun adapterDisconnectPreservesActiveSessionGuard() = runTest {
        val adapter = FakeGlassesAdapter()
        val lifecycle = GlassesLifecycle(adapter)
        lifecycle.observeConnectionState(backgroundScope)
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        adapter.disconnect()
        runCurrent()
        advanceUntilIdle()

        assertEquals(GlassesLifecycleState.Disconnected, lifecycle.state.value.connection)
        assertEquals(GlassesInputSource.GLASSES, lifecycle.state.value.inputSource)
        assertTrue(lifecycle.state.value.sessionActive)
    }

    @Test
    fun thrownConnectFailureLeavesVisibleErrorAndNoCapture() = runTest {
        val adapter = object : GlassesConnection by FakeGlassesAdapter() {
            override suspend fun connect(): Result<Unit> = throw IllegalStateException("Bluetooth unavailable")
        }
        val lifecycle = GlassesLifecycle(adapter)

        assertTrue(lifecycle.connect().isFailure)
        assertEquals(GlassesLifecycleState.Error, lifecycle.state.value.connection)
        assertEquals("Bluetooth is disabled or unavailable", lifecycle.state.value.status)
        assertEquals(GlassesInputSource.PHONE, lifecycle.state.value.inputSource)
        assertFalse(lifecycle.state.value.sessionActive)
    }

    @Test
    fun thrownDisconnectFailureKeepsSelectedSourceAndShowsError() = runTest {
        val fake = FakeGlassesAdapter()
        val adapter = object : GlassesConnection by fake {
            override suspend fun disconnect(): Result<Unit> = throw IllegalStateException("Device busy")
        }
        val lifecycle = GlassesLifecycle(adapter)
        lifecycle.connect()
        lifecycle.selectGlasses()

        assertTrue(lifecycle.disconnect().isFailure)
        assertEquals(GlassesLifecycleState.Error, lifecycle.state.value.connection)
        assertEquals(GlassesInputSource.GLASSES, lifecycle.state.value.inputSource)
        assertEquals("Device busy", lifecycle.state.value.status)
    }

    @Test
    fun permissionLossDuringCaptureRequestsStop() = runTest {
        var stopRequests = 0
        val lifecycle = GlassesLifecycle(
            FakeGlassesAdapter(),
            onCaptureStopRequested = { stopRequests++ }
        )
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        lifecycle.reportPermissionDenied("Camera permission denied")

        assertEquals(1, stopRequests)
        assertEquals(GlassesLifecycleState.Error, lifecycle.state.value.connection)
        assertFalse(lifecycle.canStartCapture())
    }

    @Test
    fun glassesDisconnectDoesNotStopPhoneCapture() = runTest {
        var stopRequests = 0
        val lifecycle = GlassesLifecycle(
            FakeGlassesAdapter(),
            onCaptureStopRequested = { stopRequests++ }
        )
        lifecycle.connect()
        lifecycle.setSessionActive(true)

        lifecycle.reportDisconnected()

        assertEquals(0, stopRequests)
        assertTrue(lifecycle.state.value.sessionActive)
        assertTrue(lifecycle.canStartCapture())
    }

    @Test
    fun displayFailureLeavesMicrophoneCaptureRunning() = runTest {
        var stopRequests = 0
        val lifecycle = GlassesLifecycle(
            FakeGlassesAdapter(),
            onCaptureStopRequested = { stopRequests++ }
        )
        lifecycle.connect()
        lifecycle.selectGlasses()
        lifecycle.setSessionActive(true)

        lifecycle.reportDisplayFailure("Glasses display write timed out")

        assertEquals(0, stopRequests)
        assertTrue(lifecycle.canStartCapture())
        assertFalse(lifecycle.state.value.displayAvailable)
        assertEquals("Glasses display write timed out", lifecycle.state.value.status)
        lifecycle.reportDisplayRecovered()
        assertTrue(lifecycle.state.value.displayAvailable)
        assertEquals("Display available", lifecycle.state.value.status)
    }
}
