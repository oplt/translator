package com.livecaption.app.data.repository

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.repository.CaptionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    private val activePartials = LinkedHashMap<String, Caption>()
    private val finalizedHistory = ArrayDeque<Caption>()
    private val finalizedByKey = HashMap<String, Caption>()
    private val lock = Any()

    override suspend fun upsertCaption(caption: Caption) {
        synchronized(lock) {
            val key = keyOf(caption.sessionId, caption.segmentId)
            val existingPartial = activePartials[key]
            val existingFinalized = finalizedByKey[key]

            val existing = existingPartial ?: existingFinalized
            if (existing != null && (existing.isFinal || caption.revision <= existing.revision)) return

            if (caption.isFinal) {
                activePartials.remove(key)
                if (existingFinalized != null) {
                    finalizedHistory.removeAll {
                        it.sessionId == caption.sessionId && it.segmentId == caption.segmentId
                    }
                }
                insertFinalizedOrdered(caption)
                finalizedByKey[key] = caption
                while (finalizedHistory.size > AppConfig.MAX_CAPTION_HISTORY_SIZE) {
                    val evicted = finalizedHistory.removeFirst()
                    finalizedByKey.remove(keyOf(evicted.sessionId, evicted.segmentId))
                }
            } else {
                activePartials[key] = caption
                while (activePartials.size > AppConfig.MAX_CAPTION_HISTORY_SIZE) {
                    val oldest = activePartials.entries.first().key
                    activePartials.remove(oldest)
                }
            }

            publish()
        }
    }

    override suspend fun discardPartial(sessionId: String, segmentId: String, finalRevision: Int) {
        synchronized(lock) {
            val key = keyOf(sessionId, segmentId)
            val partial = activePartials[key] ?: return
            if (partial.revision >= finalRevision) return
            activePartials.remove(key)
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
            val finalized = finalizedByKey[key]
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
            } else {
                val finalizedIndex = finalizedHistory.indexOfLast {
                    it.sessionId == sessionId && it.segmentId == segmentId
                }
                if (finalizedIndex >= 0) {
                    finalizedHistory[finalizedIndex] = updated
                    finalizedByKey[key] = updated
                }
            }
            publish()
        }
    }

    override fun isRevisionCurrent(sessionId: String, segmentId: String, revision: Int): Boolean {
        synchronized(lock) {
            val key = keyOf(sessionId, segmentId)
            val target = activePartials[key] ?: finalizedByKey[key] ?: return false
            return target.revision == revision
        }
    }

    override suspend fun resetSession(sessionId: String) {
        synchronized(lock) {
            activePartials.keys.removeIf { it.startsWith("$sessionId:") }
            finalizedHistory.removeAll { it.sessionId == sessionId }
            finalizedByKey.keys.removeIf { it.startsWith("$sessionId:") }
            publish()
        }
    }

    override suspend fun clearHistory() {
        synchronized(lock) {
            activePartials.clear()
            finalizedHistory.clear()
            finalizedByKey.clear()
            publish()
        }
    }

    override fun setSessionState(state: SessionState) {
        _sessionState.value = state
    }

    override fun setAudioLevel(level: Float) {
        _audioLevel.value = level.coerceIn(0f, 1f)
    }

    private fun insertFinalizedOrdered(caption: Caption) {
        val last = finalizedHistory.lastOrNull()
        if (last == null || caption.createdAtMs >= last.createdAtMs) {
            finalizedHistory.addLast(caption)
            return
        }
        val insertIndex = finalizedHistory.indexOfFirst { it.createdAtMs > caption.createdAtMs }
        if (insertIndex < 0) finalizedHistory.addLast(caption)
        else finalizedHistory.add(insertIndex, caption)
    }

    private fun publish() {
        if (activePartials.isEmpty()) {
            _captions.value = finalizedHistory.toList()
            return
        }
        val lastFinalTime = finalizedHistory.lastOrNull()?.createdAtMs ?: Long.MIN_VALUE
        val partialsInOrder = activePartials.values.all { it.createdAtMs >= lastFinalTime }
        if (partialsInOrder) {
            val partials = if (activePartials.size == 1) {
                activePartials.values
            } else {
                activePartials.values.sortedBy { it.createdAtMs }
            }
            val totalSize = finalizedHistory.size + activePartials.size
            val dropFinal = (totalSize - AppConfig.MAX_CAPTION_HISTORY_SIZE).coerceAtLeast(0)
            _captions.value = buildList(minOf(totalSize, AppConfig.MAX_CAPTION_HISTORY_SIZE)) {
                if (dropFinal < finalizedHistory.size) {
                    for (i in dropFinal until finalizedHistory.size) {
                        add(finalizedHistory[i])
                    }
                }
                addAll(partials)
            }
        } else {
            val combined = buildList(finalizedHistory.size + activePartials.size) {
                addAll(finalizedHistory)
                addAll(activePartials.values)
            }
            _captions.value = combined.sortedBy { it.createdAtMs }.takeLast(AppConfig.MAX_CAPTION_HISTORY_SIZE)
        }
    }

    private fun keyOf(sessionId: String, segmentId: String) = "$sessionId:$segmentId"
}
