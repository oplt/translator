package com.livecaption.app.domain.model

/**
 * Immutable caption model.
 * Stable sessionId + segmentId identify the caption across revisions.
 */
data class Caption(
    val sessionId: String,
    val segmentId: String,
    val revision: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val originalText: String,
    val translatedText: String?,
    val sourceLanguage: Language,
    val targetLanguage: Language,
    val isFinal: Boolean,
    val translationStatus: TranslationStatus,
    val startTimestampMs: Long = 0L,
    val endTimestampMs: Long = 0L,
    val speechStartedNanos: Long = 0L,
    val endpointNanos: Long = 0L
)

enum class TranslationStatus {
    NOT_REQUESTED,
    PENDING,
    COMPLETED,
    FAILED
}
