package com.livecaption.app.domain.audio

import com.livecaption.app.domain.model.AudioFrame
import kotlinx.coroutines.flow.Flow

/**
 * Capture source boundary shared by phone and glasses audio adapters.
 */
interface AudioSource {
    suspend fun start()
    fun frames(): Flow<AudioFrame>
    suspend fun stop()
    suspend fun cleanup()
}