package com.livecaption.app.domain.repository

import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.SessionState
import kotlinx.coroutines.flow.StateFlow

/**
 * Repository contract for captions, session state, and audio level.
 *
 * Upsert semantics:
 * - [upsertCaption] must be atomic. If a caption with the same
 *   (sessionId, segmentId) exists, it is replaced only when the incoming
 *   revision is greater than the stored revision.
 * - Translation updates must be revision-safe: a translation result
 *   for an older revision must not overwrite a newer revision.
 * - [resetSession] clears captions for the given session.
 * - [clearHistory] removes all captions while preserving session state.
 */
interface CaptionRepository {

    val captions: StateFlow<List<Caption>>
    val sessionState: StateFlow<SessionState>
    val audioLevel: StateFlow<Float>

    /**
     * Atomically upsert a caption.
     * Implementations must enforce monotonic revision ordering per segment.
     */
    suspend fun upsertCaption(caption: Caption)

    /** Retract a partial superseded by an empty final, preserving newer revisions and finals. */
    suspend fun discardPartial(sessionId: String, segmentId: String, finalRevision: Int)

    /**
     * Update translation fields only if the stored caption's revision
     * exactly matches [revision].
     */
    suspend fun updateTranslation(
        sessionId: String,
        segmentId: String,
        revision: Int,
        translatedText: String,
        status: com.livecaption.app.domain.model.TranslationStatus
    )

    /**
     * Keyed O(1) lookup to check whether the stored caption for ([sessionId], [segmentId])
     * still has [revision].
     */
    fun isRevisionCurrent(sessionId: String, segmentId: String, revision: Int): Boolean =
        captions.value.any {
            it.sessionId == sessionId && it.segmentId == segmentId && it.revision == revision
        }

    /** Remove all captions for [sessionId] without changing capture state. */
    suspend fun resetSession(sessionId: String)

    /** Clear all caption history without altering session state. */
    suspend fun clearHistory()

    /** Update the current session state. */
    fun setSessionState(state: SessionState)

    /** Update the normalized audio level in [0.0, 1.0]. */
    fun setAudioLevel(level: Float)
}
