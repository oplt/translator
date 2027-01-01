package com.livecaption.app.data.glasses.fake

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.glasses.GlassesCapabilities
import com.livecaption.app.domain.glasses.GlassesConnection
import com.livecaption.app.domain.glasses.GlassesConnectionState
import com.livecaption.app.domain.glasses.GlassesDisplay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeGlassesAdapter : GlassesConnection, GlassesDisplay {
    private val _state = MutableStateFlow<GlassesConnectionState>(
        GlassesConnectionState.Disconnected
    )
    override val state: StateFlow<GlassesConnectionState> = _state.asStateFlow()
    override val capabilities = GlassesCapabilities(
        canCaptureMicrophone = true,
        canDisplayText = true,
        canStreamVideo = false
    )

    var displayedText: String? = null
        private set

    override suspend fun connect(): Result<Unit> {
        _state.value = GlassesConnectionState.Connected
        return Result.success(Unit)
    }

    override suspend fun disconnect(): Result<Unit> {
        _state.value = GlassesConnectionState.Disconnected
        clear()
        return Result.success(Unit)
    }

    override suspend fun show(text: String): Result<Unit> {
        displayedText = text.take(AppConfig.MAX_CAPTION_HISTORY_SIZE)
        return Result.success(Unit)
    }

    override suspend fun clear(): Result<Unit> {
        displayedText = null
        return Result.success(Unit)
    }
}