package com.livecaption.app.core

/**
 * Typed application errors. Sealed hierarchy for exhaustive handling.
 * No Android dependencies in this file.
 */
sealed interface AppError {

    /** Microphone permission was denied or revoked. */
    data object MicrophonePermissionDenied : AppError

    /** Audio capture failed (device unavailable, interrupted, etc.). */
    data class AudioCaptureFailure(val reason: String) : AppError

    /** Required ASR or translation model is not available. */
    data class ModelUnavailable(val modelId: String, val reason: String) : AppError

    /** Requested language is not supported by ASR or translation. */
    data class UnsupportedLanguage(val languageTag: String, val capability: String) : AppError

    /** Speech recognition inference failed. */
    data class InferenceFailure(val segmentId: String, val reason: String) : AppError

    /** Translation failed for a caption. */
    data class TranslationFailure(val segmentId: String, val reason: String) : AppError

    /** Resource cleanup or lifecycle failure. */
    data class ResourceFailure(val resource: String, val reason: String) : AppError

    /** Generic recoverable error. */
    data class Recoverable(val reason: String) : AppError

    /** Fatal error requiring session termination. */
    data class Fatal(val reason: String) : AppError
}