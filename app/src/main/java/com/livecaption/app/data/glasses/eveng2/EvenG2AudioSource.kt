package com.livecaption.app.data.glasses.eveng2

import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.model.AudioFrame
import kotlinx.coroutines.flow.Flow

/**
 * Vendor-neutral wrapper for a confirmed Even G2-equivalent audio source.
 * It does not create or claim hardware support; the supplied source owns capture.
 */
class EvenG2AudioSource(
    private val delegate: AudioSource
) : AudioSource {
    override suspend fun start() = delegate.start()
    override fun frames(): Flow<AudioFrame> = delegate.frames()
    override suspend fun stop() = delegate.stop()
    override suspend fun cleanup() = delegate.cleanup()
}