package com.livecaption.app.domain.model

/**
 * Recognition result for a single segment revision.
 * Carries session and segment identity for revision-safe upsert.
 */
data class RecognitionResult(
    val sessionId: String,
    val segmentId: String,
    val revision: Int,
    val text: String,
    val startTimestampMs: Long,
    val endTimestampMs: Long,
    val language: Language,
    val isFinal: Boolean
)