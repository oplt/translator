package com.livecaption.app.domain.glasses

import kotlinx.coroutines.flow.StateFlow

sealed interface GlassesConnectionState {
    data object Disconnected : GlassesConnectionState
    data object Connecting : GlassesConnectionState
    data object Connected : GlassesConnectionState
    data class Error(val message: String) : GlassesConnectionState
}

interface GlassesConnection {
    val state: StateFlow<GlassesConnectionState>
    val capabilities: GlassesCapabilities
    suspend fun connect(): Result<Unit>
    suspend fun disconnect(): Result<Unit>
}

interface ReplaceableGlassesConnection : GlassesConnection {
    fun releaseObserver()
}