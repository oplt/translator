package com.livecaption.app.core

/**
 * Immutable application-wide configuration defaults.
 * All values are compile-time constants; no runtime mutation.
 */
object AppConfig {

    // Audio format
    const val SAMPLE_RATE_HZ = 16_000
    const val CHANNEL_COUNT = 1
    const val AUDIO_ENCODING = 2
    const val BYTES_PER_SAMPLE = 2

    // Frame duration (20 ms is a standard VAD/ASR frame)
    const val FRAME_DURATION_MS = 20
    const val FRAME_SAMPLES = SAMPLE_RATE_HZ * FRAME_DURATION_MS / 1000 // 320
    const val FRAME_BYTES = FRAME_SAMPLES * BYTES_PER_SAMPLE // 640

    // VAD thresholds (Silero VAD typical defaults)
    const val VAD_THRESHOLD = 0.5f
    const val VAD_MIN_SPEECH_DURATION_MS = 250
    const val VAD_MIN_SILENCE_DURATION_MS = 500
    const val VAD_SPEECH_PAD_MS = 200

    // Pre-roll: audio retained before VAD confirms speech onset
    const val PRE_ROLL_FRAMES = 10 // 200 ms at 20 ms/frame

    // Decoding intervals
    const val PARTIAL_DECODE_INTERVAL_MS = 300
    const val FINAL_DECODE_INTERVAL_MS = 1_000

    // Maximum segment length before forced finalization (10 seconds)
    const val MAX_SEGMENT_DURATION_MS = 10_000
    const val MAX_SEGMENT_FRAMES = MAX_SEGMENT_DURATION_MS / FRAME_DURATION_MS

    // Translation debounce to avoid flooding ML Kit with partial results
    const val TRANSLATION_DEBOUNCE_MS = 400

    // Bounded queue capacities
    const val AUDIO_FRAME_QUEUE_CAPACITY = 64
    const val RECOGNITION_RESULT_QUEUE_CAPACITY = 16
    const val TRANSLATION_QUEUE_CAPACITY = 8

    // Bounded caption history
    const val MAX_CAPTION_HISTORY_SIZE = 500

    // Model storage
    const val MODELS_DIR_NAME = "models"
    const val MODELS_MANIFEST_ASSET = "models.json"
}