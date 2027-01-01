package com.livecaption.app.data.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.AudioFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Continuous AudioRecord capture at 16 kHz mono PCM16.
 * Emits owned [AudioFrame]s through a bounded Flow.
 * Releases the microphone on cancellation or error.
 */
class AudioRecorder(
    private val audioSource: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
    private val metrics: SessionMetrics? = null,
    private val enableNoiseSuppressor: Boolean = false
) {

    private val stopRequested = AtomicBoolean(false)

    fun stop() { stopRequested.set(true) }
    fun reset() { stopRequested.set(false) }

    @SuppressLint("MissingPermission")
    fun frames(): Flow<AudioFrame> = flow {
        val minBuffer = AudioRecord.getMinBufferSize(
            AppConfig.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            throw AudioCaptureException(AppError.AudioCaptureFailure("Invalid min buffer size: $minBuffer"))
        }

        val bufferSizeBytes = maxOf(minBuffer, AppConfig.FRAME_BYTES * 4)
        val recorder = try {
            AudioRecord(
                audioSource,
                AppConfig.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
        } catch (e: SecurityException) {
            throw AudioCaptureException(AppError.MicrophonePermissionDenied)
        } catch (e: Exception) {
            throw AudioCaptureException(AppError.AudioCaptureFailure(e.message ?: "AudioRecord init failed"))
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw AudioCaptureException(AppError.AudioCaptureFailure("AudioRecord not initialized"))
        }

        val pcmBuffer = ShortArray(AppConfig.FRAME_SAMPLES)
        var totalSamples = 0L
        var lastConfigurationCheck = 0L
        val noiseSuppressor = if (enableNoiseSuppressor && NoiseSuppressor.isAvailable()) {
            try {
                NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw AudioCaptureException(AppError.AudioCaptureFailure("Recording did not start"))
            }

            var previousRead = 0L
            while (currentCoroutineContext().isActive && !stopRequested.get()) {
                if (totalSamples - lastConfigurationCheck >= AppConfig.SAMPLE_RATE_HZ / 2) {
                    lastConfigurationCheck = totalSamples
                    if (recorder.activeRecordingConfiguration?.isClientSilenced == true) {
                        throw AudioCaptureException(AppError.AudioCaptureFailure(
                            "Microphone was interrupted or silenced by Android. Start again when available."
                        ))
                    }
                }
                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (read < 0) {
                    throw AudioCaptureException(AppError.AudioCaptureFailure("AudioRecord read error: $read"))
                }
                if (read == 0) continue
                val captured = metrics?.now() ?: 0L
                if (previousRead != 0L) {
                    val gap = captured - previousRead
                    metrics?.elapsed("capture_read_gap_ms", previousRead, captured)
                    if (gap > AppConfig.FRAME_DURATION_MS * 3_000_000L) metrics?.count("capture_stalls")
                }
                previousRead = captured

                val samples = if (read == pcmBuffer.size) {
                    pcmBuffer.copyOf()
                } else {
                    pcmBuffer.copyOf(read)
                }
                val rms = AudioFrame.computeRms(samples)
                totalSamples += read
                val timestampMs = totalSamples * 1000 / AppConfig.SAMPLE_RATE_HZ

                val emitStarted = System.nanoTime()
                emit(
                    AudioFrame(
                        sampleRateHz = AppConfig.SAMPLE_RATE_HZ,
                        samples = samples,
                        timestampMs = timestampMs,
                        rmsLevel = rms,
                        capturedNanos = captured
                    )
                )
                if (System.nanoTime() - emitStarted >= AppConfig.AUDIO_FRAME_BACKPRESSURE_LIMIT_MS * 1_000_000L) {
                    metrics?.count("capture_backpressure_stops")
                    throw AudioCaptureException(AppError.AudioCaptureFailure(
                        "Audio processing could not keep up. Some audio may have been missed. Start again with a faster speech model."
                    ))
                }
            }
        } catch (e: SecurityException) {
            throw AudioCaptureException(AppError.MicrophonePermissionDenied)
        } finally {
            try {
                noiseSuppressor?.release()
            } catch (_: Exception) {
            }
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: Exception) {
            }
            recorder.release()
        }
    }.buffer(AppConfig.AUDIO_FRAME_QUEUE_CAPACITY).flowOn(Dispatchers.IO)

    class AudioCaptureException(val error: AppError) : Exception(error.toString())
}
