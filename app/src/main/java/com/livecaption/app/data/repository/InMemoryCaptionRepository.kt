package com.livecaption.app.data.repository

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.repository.CaptionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe in-memory caption repository.
 * - StateFlow updates are atomic via MutableStateFlow.update
 * - Stale revisions and stale translations are rejected
 * - Finalized history is bounded by AppConfig.MAX_CAPTION_HISTORY_SIZE
 * - Active partial captions are kept separately until finalized
 */
class InMemoryCaptionRepository : CaptionRepository {

    private val _captions = MutableStateFlow<List<Caption>>(emptyList())
    override val captions: StateFlow<List<Caption>> = _captions.asStateFlow()

    private val _sessionState = MutableStateFlow<SessionState>(SessionState.Idle)
    override val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    override val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val activePartials = ConcurrentHashMap<String, Caption>()
    private val finalizedHistory = ArrayDeque<Caption>()
    private val lock = Any()

    override suspend fun upsertCaption(caption: Caption) {
        synchronized(lock) {
            val key = keyOf(caption.sessionId, caption.segmentId)
            val existingPartial = activePartials[key]
            val existingFinalized = finalizedHistory.lastOrNull {
                it.sessionId == caption.sessionId && it.segmentId == caption.segmentId
            }

            val existing = existingPartial ?: existingFinalized
            if (existing != null && (existing.isFinal || caption.revision <= existing.revision)) return

            if (caption.isFinal) {
                activePartials.remove(key)
                finalizedHistory.removeAll {
                    it.sessionId == caption.sessionId && it.segmentId == caption.segmentId
                }
                finalizedHistory.addLast(caption)
                while (finalizedHistory.size > AppConfig.MAX_CAPTION_HISTORY_SIZE) {
                    finalizedHistory.removeFirst()
                }
            } else {
                activePartials[key] = caption
                while (activePartials.size > AppConfig.MAX_CAPTION_HISTORY_SIZE) {
                    val oldest = activePartials.minBy { it.value.createdAtMs }.key
                    activePartials.remove(oldest)
                }
            }

            publish()
        }
    }

    override suspend fun updateTranslation(
        sessionId: String,
        segmentId: String,
        revision: Int,
        translatedText: String,
        status: TranslationStatus
    ) {
        synchronized(lock) {
            val key = keyOf(sessionId, segmentId)
            val partial = activePartials[key]
            val finalizedIndex = finalizedHistory.indexOfLast {
                it.sessionId == sessionId && it.segmentId == segmentId
            }
            val finalized = if (finalizedIndex >= 0) finalizedHistory[finalizedIndex] else null

            val target = partial ?: finalized ?: return
            if (target.revision != revision) return
            if (target.translationStatus == TranslationStatus.COMPLETED &&
                status == TranslationStatus.PENDING
            ) return

            val updated = target.copy(
                translatedText = translatedText,
                translationStatus = status,
                updatedAtMs = System.currentTimeMillis()
            )

            if (partial != null) {
                activePartials[key] = updated
            } else if (finalizedIndex >= 0) {
                finalizedHistory[finalizedIndex] = updated
            }
            publish()
        }
    }

    override suspend fun resetSession(sessionId: String) {
        synchronized(lock) {
            activePartials.keys.removeIf { it.startsWith("$sessionId:") }
            finalizedHistory.removeAll { it.sessionId == sessionId }
            publish()
        }
    }

    override suspend fun clearHistory() {
        synchronized(lock) {
            activePartials.clear()
            finalizedHistory.clear()
            publish()
        }
    }

    override fun setSessionState(state: SessionState) {
        _sessionState.value = state
    }

    override fun setAudioLevel(level: Float) {
        _audioLevel.value = level.coerceIn(0f, 1f)
    }

    private fun publish() {
        val combined = buildList {
            addAll(finalizedHistory)
            addAll(activePartials.values)
        }
        _captions.value = combined.sortedBy { it.createdAtMs }.takeLast(AppConfig.MAX_CAPTION_HISTORY_SIZE)
    }

    private fun keyOf(sessionId: String, segmentId: String) = "$sessionId:$segmentId"
}
