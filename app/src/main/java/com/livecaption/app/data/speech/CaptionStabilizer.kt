package com.livecaption.app.data.speech

import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.RecognitionResult
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.core.AppConfig

/**
 * Deterministic caption stabilization:
 * - stable segment IDs (preserved from recognition)
 * - monotonic revisions (reject stale results)
 * - whitespace normalization
 * - full utterance snapshots replace earlier hypotheses
 * - immutable finalized source text
 * - bounded revision history; repeated speech is preserved
 */
class CaptionStabilizer {

    private val latestBySegment = linkedMapOf<String, Caption>()

    @Synchronized
    fun stabilize(result: RecognitionResult, targetLanguage: com.livecaption.app.domain.model.Language): Caption? {
        val normalizedText = normalizeWhitespace(result.text)
        val key = "${result.sessionId}:${result.segmentId}"
        val existing = latestBySegment[key]
        if (normalizedText.isEmpty() && (existing == null || !result.isFinal)) return null

        if (existing != null) {
            if (result.revision <= existing.revision) return null // stale
            if (existing.isFinal) return null // finalized source text is immutable

            val mergedText = normalizedText.ifEmpty { existing.originalText }
            val updated = existing.copy(
                revision = result.revision,
                updatedAtMs = System.currentTimeMillis(),
                originalText = mergedText,
                translatedText = null,
                isFinal = result.isFinal,
                translationStatus = if (result.isFinal && result.language != targetLanguage) TranslationStatus.PENDING else TranslationStatus.NOT_REQUESTED
            )
            latestBySegment[key] = updated
            return updated
        }

        val caption = Caption(
            sessionId = result.sessionId,
            segmentId = result.segmentId,
            revision = result.revision,
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            originalText = normalizedText,
            translatedText = null,
            sourceLanguage = result.language,
            targetLanguage = targetLanguage,
            isFinal = result.isFinal,
            translationStatus = if (result.isFinal && result.language != targetLanguage) TranslationStatus.PENDING else TranslationStatus.NOT_REQUESTED
        )
        latestBySegment[key] = caption
        while (latestBySegment.size > AppConfig.MAX_CAPTION_HISTORY_SIZE) {
            latestBySegment.remove(latestBySegment.keys.first())
        }
        return caption
    }

    @Synchronized
    fun clearSession(sessionId: String) {
        latestBySegment.keys.removeIf { it.startsWith("$sessionId:") }
    }

    @Synchronized
    fun clearAll() = latestBySegment.clear()

    private fun normalizeWhitespace(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

}
