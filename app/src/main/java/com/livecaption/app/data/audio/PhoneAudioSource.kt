package com.livecaption.app.data.audio

import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.model.AudioFrame
import kotlinx.coroutines.flow.Flow

class PhoneAudioSource(
    private val recorder: AudioRecorder
) : AudioSource {
    override suspend fun start() {
        recorder.reset()
    }

    override fun frames(): Flow<AudioFrame> = recorder.frames()

    override suspend fun stop() {
        recorder.stop()
    }

    override suspend fun cleanup() {
        recorder.stop()
    }
}