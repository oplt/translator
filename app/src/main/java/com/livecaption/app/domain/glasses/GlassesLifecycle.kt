package com.livecaption.app.domain.glasses

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

enum class GlassesInputSource {
    PHONE,
    GLASSES
}

enum class GlassesLifecycleState {
    Disconnected,
    Connecting,
    Connected,
    Error
}

data class GlassesLifecycleUiState(
    val connection: GlassesLifecycleState = GlassesLifecycleState.Disconnected,
    val inputSource: GlassesInputSource = GlassesInputSource.PHONE,
    val microphoneAvailable: Boolean = false,
    val displayAvailable: Boolean = false,
    val sessionActive: Boolean = false,
    val status: String = "Disconnected"
)

class GlassesLifecycle(
    private var connection: GlassesConnection,
    private val onSourceChanged: (GlassesInputSource) -> Boolean = { true },
    private val onCaptureStopRequested: () -> Unit = {}
) {
    private var observerScope: CoroutineScope? = null
    private var observerJob: Job? = null
    private val _state = MutableStateFlow(
        GlassesLifecycleUiState(
            connection = GlassesLifecycleState.Disconnected,
            inputSource = GlassesInputSource.PHONE,
            microphoneAvailable = false,
            displayAvailable = false,
            sessionActive = false,
            status = "Disconnected"
        )
    )
    val state: StateFlow<GlassesLifecycleUiState> = _state.asStateFlow()

    fun replaceConnection(connection: GlassesConnection) {
        observerJob?.cancel()
        observerJob = null
        this.connection = connection
        _state.value = lifecycleState(
            connection = GlassesLifecycleState.Disconnected,
            status = "Disconnected"
        ).copy(inputSource = GlassesInputSource.PHONE)
        onSourceChanged(GlassesInputSource.PHONE)
        observerScope?.let(::observeConnectionState)
    }

    fun observeConnectionState(scope: CoroutineScope) {
        observerScope = scope
        observerJob?.cancel()
        observerJob = scope.launch {
            connection.state.collect { state ->
                when (state) {
                    GlassesConnectionState.Connecting ->
                        _state.value = lifecycleState(
                            connection = GlassesLifecycleState.Connecting,
                            status = "Connecting"
                        )
                    GlassesConnectionState.Connected ->
                        _state.value = lifecycleState(
                            connection = GlassesLifecycleState.Connected,
                            status = "Connected"
                        )
                    GlassesConnectionState.Disconnected ->
                        reportDisconnected()
                    is GlassesConnectionState.Error ->
                        reportAdapterError(state.message)
                }
            }
        }
    }

    suspend fun connect(): Result<Unit> {
        if (_state.value.sessionActive) {
            return Result.failure(IllegalStateException("Stop capture before connecting"))
        }
        _state.value = lifecycleState(
            connection = GlassesLifecycleState.Connecting,
            status = "Connecting"
        )
        val result = try {
            connection.connect().let { outcome ->
                if (outcome.isSuccess && connection.state.value != GlassesConnectionState.Connected) {
                    Result.failure(IllegalStateException("Glasses did not become connected"))
                } else outcome
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
        return result.fold(
            onSuccess = {
                _state.value = lifecycleState(
                    connection = GlassesLifecycleState.Connected,
                    status = "Connected"
                )
                Result.success(Unit)
            },
            onFailure = { error ->
                val message = error.message ?: "Connection failed"
                val normalized = when {
                    message.contains("bluetooth", ignoreCase = true) -> "Bluetooth is disabled or unavailable"
                    message.contains("firmware", ignoreCase = true) -> "Incompatible firmware: $message"
                    message.contains("out of range", ignoreCase = true) ||
                        message.contains("disconnected", ignoreCase = true) -> "Out of range or glasses disconnected"
                    else -> message
                }
                _state.value = lifecycleState(
                    connection = GlassesLifecycleState.Error,
                    status = normalized
                )
                Result.failure(error)
            }
        )
    }

    suspend fun disconnect(): Result<Unit> {
        if (_state.value.sessionActive) {
            return Result.failure(IllegalStateException("Stop capture before disconnecting"))
        }
        val result = try {
            connection.disconnect()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
        _state.value = lifecycleState(
            connection = if (result.isSuccess) GlassesLifecycleState.Disconnected
            else GlassesLifecycleState.Error,
            status = if (result.isSuccess) "Disconnected"
            else result.exceptionOrNull()?.message ?: "Disconnect failed"
        )
        if (result.isSuccess) {
            setSessionActive(false)
            selectPhone()
        }
        return result
    }

    fun selectGlasses(): Boolean {
        val current = _state.value
        if (current.sessionActive) return false
        if (current.connection != GlassesLifecycleState.Connected ||
            !current.microphoneAvailable ||
            connection.state.value != GlassesConnectionState.Connected
        ) return false
        if (!onSourceChanged(GlassesInputSource.GLASSES)) return false
        _state.value = current.copy(
            inputSource = GlassesInputSource.GLASSES,
            status = "Glasses selected"
        )
        return true
    }

    fun selectPhone(): Boolean {
        if (_state.value.sessionActive) return false
        if (!onSourceChanged(GlassesInputSource.PHONE)) return false
        _state.value = _state.value.copy(
            inputSource = GlassesInputSource.PHONE,
            status = if (_state.value.connection == GlassesLifecycleState.Connected)
                "Phone selected"
            else _state.value.status
        )
        return true
    }

    fun setSessionActive(active: Boolean) {
        _state.value = _state.value.copy(sessionActive = active)
    }

    fun canStartCapture(): Boolean =
        _state.value.inputSource == GlassesInputSource.PHONE ||
            (_state.value.connection == GlassesLifecycleState.Connected &&
                _state.value.microphoneAvailable &&
                connection.state.value == GlassesConnectionState.Connected)

    fun reportPermissionDenied(message: String) {
        reportAdapterError(message)
    }

    fun reportBluetoothDisabled() {
        reportPermissionDenied("Bluetooth is disabled")
    }

    fun reportDisplayFailure(message: String) {
        _state.value = _state.value.copy(displayAvailable = false, status = message)
    }

    fun reportDisplayRecovered() {
        val current = _state.value
        if (current.connection == GlassesLifecycleState.Connected && !current.displayAvailable) {
            _state.value = current.copy(displayAvailable = true, status = "Display available")
        }
    }

    fun reportDisconnected(message: String = "Out of range or glasses disconnected") {
        val previous = _state.value
        _state.value = lifecycleState(
            connection = GlassesLifecycleState.Disconnected,
            status = message
        )
        if (previous.sessionActive && previous.inputSource == GlassesInputSource.GLASSES) {
            onCaptureStopRequested()
        }
    }

    fun reportAdapterError(message: String) {
        val previous = _state.value
        _state.value = lifecycleState(
            connection = GlassesLifecycleState.Error,
            status = message
        )
        if (previous.sessionActive && previous.inputSource == GlassesInputSource.GLASSES) {
            onCaptureStopRequested()
        }
    }

    private fun lifecycleState(
        connection: GlassesLifecycleState,
        status: String = if (connection == GlassesLifecycleState.Disconnected)
            "Disconnected"
        else if (connection == GlassesLifecycleState.Connected)
            "Connected"
        else ""
    ): GlassesLifecycleUiState {
        val capabilities = this.connection.capabilities
        val currentSource = _state.value.inputSource
        return GlassesLifecycleUiState(
            connection = connection,
            inputSource = currentSource,
            microphoneAvailable = connection == GlassesLifecycleState.Connected &&
                capabilities.canCaptureMicrophone,
            displayAvailable = connection == GlassesLifecycleState.Connected &&
                capabilities.canDisplayText,
            sessionActive = _state.value.sessionActive,
            status = status
        )
    }
}
