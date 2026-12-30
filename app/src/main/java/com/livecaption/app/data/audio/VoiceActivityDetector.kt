package com.livecaption.app.data.audio

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.AudioFrame
import com.livecaption.app.domain.model.SpeechSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Runs Silero on exact 512-sample windows; endpointing owns bounded partial snapshots. */
class VoiceActivityDetector(private val modelPath: String) {
    fun segments(sessionId: String, frames: Flow<AudioFrame>): Flow<SpeechSegment> = flow {
        val vad = Vad(config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(model = modelPath),
            sampleRate = AppConfig.SAMPLE_RATE_HZ, numThreads = 1
        ))
        val segmenter = SpeechSegmenter(sessionId)
        val window = ShortArray(512)
        var filled = 0
        try {
            frames.collect { frame ->
                require(frame.sampleRateHz == AppConfig.SAMPLE_RATE_HZ)
                var offset = 0
                while (offset < frame.samples.size) {
                    val count = minOf(window.size - filled, frame.samples.size - offset)
                    frame.samples.copyInto(window, filled, offset, offset + count)
                    filled += count
                    offset += count
                    if (filled == window.size) {
                        val probability = vad.compute(FloatArray(512) { window[it] / 32768f })
                        segmenter.accept(window, probability >= AppConfig.VAD_THRESHOLD).forEach { emit(it) }
                        filled = 0
                    }
                }
            }
            if (filled > 0) {
                val probability = vad.compute(FloatArray(512) { if (it < filled) window[it] / 32768f else 0f })
                segmenter.accept(window.copyOf(filled), probability >= AppConfig.VAD_THRESHOLD).forEach { emit(it) }
            }
            segmenter.flush()?.let { emit(it) }
        } finally {
            vad.release()
        }
    }.flowOn(Dispatchers.Default)
}
