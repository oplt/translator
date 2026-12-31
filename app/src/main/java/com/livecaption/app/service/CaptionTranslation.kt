package com.livecaption.app.service

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.engine.SpeechTranslationEngine
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.SpeechSegment
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.repository.CaptionRepository
import com.livecaption.app.metrics.SessionMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps optional partial work outside the final translation path until its debounce expires. */
internal class CaptionTranslation(
    private val engine: SpeechTranslationEngine,
    private val repository: CaptionRepository,
    private val priority: InferencePriority?,
    private val metrics: SessionMetrics?,
    private val scope: CoroutineScope
) {
    private data class Work(val caption: Caption, val segment: SpeechSegment, val publishedNanos: Long)

    private val queue = CoalescingQueue<Work>(
        AppConfig.TRANSLATION_QUEUE_CAPACITY, metrics, "translation",
        isPartial = { !it.caption.isFinal },
        prioritizeFinals = true,
        maxBytes = AppConfig.TRANSLATION_QUEUE_MAX_BYTES,
        bytesOf = { it.segment.samples.size * AppConfig.BYTES_PER_SAMPLE }
    ) { it.caption.segmentId }
    private val lock = Any()
    private var debounce: Job? = null
    @Volatile private var latestPartial: Work? = null

    suspend fun submit(caption: Caption, segment: SpeechSegment, published: Long, translatePartials: Boolean) {
        val work = Work(caption, segment, published)
        val accepted = synchronized(lock) {
            invalidatePartial()
            when {
                caption.sourceLanguage == caption.targetLanguage -> true
                caption.isFinal -> queue.offer(work)
                else -> {
                    if (translatePartials) debounce(work)
                    true
                }
            }
        }
        if (!accepted) update(work, "", TranslationStatus.FAILED)
    }

    private fun debounce(work: Work) {
        latestPartial = work
        debounce = scope.launch {
            delay(AppConfig.TRANSLATION_DEBOUNCE_MS.toLong())
            synchronized(lock) {
                if (latestPartial === work) queue.offer(work)
            }
        }
    }

    fun supersedePartial() = synchronized(lock) { invalidatePartial() }

    private fun invalidatePartial() {
        if (debounce?.isActive == true) metrics?.count("translation_partial_debounce_cancelled")
        debounce?.cancel()
        debounce = null
        latestPartial = null
        queue.discardPartials()
    }

    suspend fun run() {
        queue.items.collect { work ->
            if (priority != null) priority.translate { translate(work) } else translate(work)
        }
    }

    private fun isCurrent(work: Work): Boolean {
        val caption = work.caption
        return (caption.isFinal || latestPartial === work) &&
            repository.isRevisionCurrent(caption.sessionId, caption.segmentId, caption.revision)
    }

    private suspend fun translate(work: Work) {
        if (!isCurrent(work)) {
            if (!work.caption.isFinal) metrics?.count("translation_partial_stale")
            return
        }

        update(work, "", TranslationStatus.PENDING)
        try {
            val start = metrics?.now() ?: 0L
            val caption = work.caption
            val translated = engine.translate(work.segment, caption.sourceLanguage, caption.targetLanguage)
            metrics?.elapsed("translation_request_ms", start)
            if (isCurrent(work)) {
                val status = if (translated.isBlank()) TranslationStatus.FAILED else TranslationStatus.COMPLETED
                update(work, translated, status)
                if (caption.isFinal && status == TranslationStatus.COMPLETED) {
                    metrics?.elapsed("final_caption_to_translation_ms", work.publishedNanos)
                } else if (caption.isFinal) metrics?.count("translation_final_empty")
            } else if (!caption.isFinal) metrics?.count("translation_partial_stale")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (isCurrent(work)) {
                if (work.caption.isFinal) metrics?.count("translation_final_failed")
                update(work, "", TranslationStatus.FAILED)
            }
        }
    }

    private suspend fun update(work: Work, text: String, status: TranslationStatus) {
        val caption = work.caption
        repository.updateTranslation(caption.sessionId, caption.segmentId, caption.revision, text, status)
    }

    fun close() = synchronized(lock) {
        invalidatePartial()
        queue.close()
    }
}
