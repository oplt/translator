package com.livecaption.app.ui.glasses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.glasses.GlassesInputSource
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GlassesViewModel : ViewModel() {
    private val lifecycle = AppContainer.glassesLifecycle

    val state: StateFlow<com.livecaption.app.domain.glasses.GlassesLifecycleUiState> =
        lifecycle.state.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            lifecycle.state.value
        )

    fun connect() {
        viewModelScope.launch {
            lifecycle.connect()
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            lifecycle.disconnect()
        }
    }

    fun selectPhone() {
        lifecycle.selectPhone()
    }

    fun selectGlasses() {
        lifecycle.selectGlasses()
    }

    fun reportPermissionDenied(message: String) {
        lifecycle.reportPermissionDenied(message)
    }

    fun reportBluetoothDisabled() {
        lifecycle.reportBluetoothDisabled()
    }

    fun reportDisconnected(message: String) {
        lifecycle.reportDisconnected(message)
    }

    fun reportAdapterError(message: String) {
        lifecycle.reportAdapterError(message)
    }

    fun isGlassesSelected() = lifecycle.state.value.inputSource == GlassesInputSource.GLASSES
}
