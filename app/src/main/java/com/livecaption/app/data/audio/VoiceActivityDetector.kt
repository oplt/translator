package com.livecaption.app.data.audio

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.AudioFrame
import com.livecaption.app.domain.model.SpeechSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.CancellationException

/** Runs Silero on exact 512-sample windows; endpointing owns bounded partial snapshots. */
class VoiceActivityDetector(
    private val modelPath: String,
    private val metrics: SessionMetrics? = null,
    private val profile: SegmentationProfile = SegmentationProfile()
) {
    fun segments(
        sessionId: String,
        frames: Flow<AudioFrame>,
        partialIntervalMs: () -> Int? = { AppConfig.PARTIAL_DECODE_INTERVAL_MS },
        endsSentence: (String) -> Boolean = { false }
    ): Flow<SpeechSegment> = flow {
        fun now() = metrics?.now() ?: 0L
        val loadStart = now()
        val vad = Vad(config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(model = modelPath),
            sampleRate = AppConfig.SAMPLE_RATE_HZ, numThreads = 1
        ))
        metrics?.elapsed("vad_model_load_ms", loadStart)
        val segmenter = SpeechSegmenter(sessionId, profile, partialIntervalMs, endsSentence)
        val window = ShortArray(512)
        // Owned exclusively by this single sequential collector; safe to reuse across windows.
        val floatWindow = FloatArray(512)
        var filled = 0
        var windowStart = 0L
        var sourceFailure: Exception? = null
        var previousFrameTimestampMs = -1L
        try {
            frames.catch { error ->
                if (error !is Exception) throw error
                sourceFailure = error
            }.collect { frame ->
                require(frame.sampleRateHz == AppConfig.SAMPLE_RATE_HZ)
                if (previousFrameTimestampMs >= 0L &&
                    AudioFrameNormalizer.isMissingFrame(previousFrameTimestampMs, frame.timestampMs)
                ) {
                    val gapFailure = IllegalStateException(
                        "Audio frame gap: timestamp jumped from $previousFrameTimestampMs ms to ${frame.timestampMs} ms"
                    )
                    if (filled > 0) {
                        for (i in 0 until 512) {
                            floatWindow[i] = if (i < filled) window[i] / 32768f else 0f
                        }
                        val probability = vad.compute(floatWindow)
                        segmenter.accept(window.copyOf(filled), probability >= profile.threshold, windowStart, ::now)
                            .forEach { emit(it) }
                        filled = 0
                    }
                    segmenter.flush(::now)?.let { emit(it) }
                    throw gapFailure
                }
                previousFrameTimestampMs = frame.timestampMs
                var offset = 0
                while (offset < frame.samples.size) {
                    val count = minOf(window.size - filled, frame.samples.size - offset)
                    if (filled == 0 && frame.capturedNanos != 0L) {
                        windowStart = frame.capturedNanos -
                            (frame.samples.size - offset) * 1_000_000_000L / frame.sampleRateHz
                    }
                    frame.samples.copyInto(window, filled, offset, offset + count)
                    filled += count
                    offset += count
                    if (filled == window.size) {
                        for (i in 0 until 512) floatWindow[i] = window[i] / 32768f
                        val vadStart = now()
                        val probability = vad.compute(floatWindow)
                        metrics?.elapsed("vad_compute_ms", vadStart)
                        metrics?.elapsed("capture_to_vad_ms", frame.capturedNanos)
                        segmenter.accept(window, probability >= profile.threshold, windowStart, ::now)
                            .forEach { emit(it) }
                        filled = 0
                    }
                }
            }
            if (filled > 0) {
                for (i in 0 until 512) floatWindow[i] = if (i < filled) window[i] / 32768f else 0f
                val probability = vad.compute(floatWindow)
                segmenter.accept(window.copyOf(filled), probability >= profile.threshold, windowStart, ::now)
                    .forEach { emit(it) }
            }
            segmenter.flush(::now)?.let { emit(it) }
            sourceFailure?.let { throw it }
        } catch (cancellation: CancellationException) {
            if (filled > 0) {
                for (i in 0 until 512) {
                    floatWindow[i] = if (i < filled) window[i] / 32768f else 0f
                }
                val probability = vad.compute(floatWindow)
                segmenter.accept(window.copyOf(filled), probability >= profile.threshold, windowStart, ::now)
                    .forEach { emit(it) }
            }
            segmenter.flush(::now)?.let { emit(it) }
            throw cancellation
        } finally {
            vad.release()
        }
    }.buffer(AppConfig.VAD_SEGMENT_QUEUE_CAPACITY).flowOn(Dispatchers.Default)
}
