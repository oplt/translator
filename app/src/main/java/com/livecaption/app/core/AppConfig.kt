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
    const val VAD_MIN_SPEECH_DURATION_MS = 160
    const val VAD_MIN_SILENCE_DURATION_MS = 320
    const val VAD_PRE_ROLL_MS = 200
    const val VAD_FORCED_CUT_OVERLAP_MS = 320
    // Five seconds of trailing feature padding gives Whisper room to end the decode.
    const val WHISPER_TAIL_PADDING_FRAMES = 500
    const val ASR_NUM_THREADS = 2
    const val MAX_ASR_THREADS = 4

    // Decoding intervals
    const val PARTIAL_DECODE_INTERVAL_MS = 300
    const val LOW_RAM_PARTIAL_DECODE_INTERVAL_MS = 600
    const val MAX_PARTIAL_DECODE_INTERVAL_MS = 2_000

    // Live finalization limit and hard input limit for the offline recognizer.
    const val LIVE_SEGMENT_DURATION_MS = 5_000
    const val MAX_SEGMENT_DURATION_MS = 10_000

    // Wait for a stable partial caption before translating it.
    const val TRANSLATION_DEBOUNCE_MS = 400

    // Bounded queue capacities
    // Five seconds of PCM frame headroom and up to 4 MiB of finalized phrase audio.
    const val AUDIO_FRAME_QUEUE_CAPACITY = 250
    const val AUDIO_FRAME_BACKPRESSURE_LIMIT_MS = 100L
    const val RECOGNITION_RESULT_QUEUE_CAPACITY = 80
    const val RECOGNITION_QUEUE_MAX_BYTES = 4 * 1024 * 1024
    // Keep headroom for audio buffered before capture receives a stop request.
    const val RECOGNITION_DRAIN_RESERVE_ITEMS = 16
    const val RECOGNITION_DRAIN_RESERVE_BYTES =
        2 * SAMPLE_RATE_HZ * BYTES_PER_SAMPLE * (MAX_SEGMENT_DURATION_MS / 1000)
    const val VAD_SEGMENT_QUEUE_CAPACITY = 1
    const val TRANSLATION_QUEUE_CAPACITY = RECOGNITION_RESULT_QUEUE_CAPACITY + 1
    const val TRANSLATION_QUEUE_MAX_BYTES = 4 * 1024 * 1024
    const val SESSION_DRAIN_TIMEOUT_MS = 120_000L
    const val AUDIO_SOURCE_CLEANUP_TIMEOUT_MS = 1_000L

    // Bounded caption history
    const val MAX_CAPTION_HISTORY_SIZE = 500

    // Model storage
    const val MODELS_DIR_NAME = "models"
    const val MODELS_MANIFEST_ASSET = "models.json"
}
