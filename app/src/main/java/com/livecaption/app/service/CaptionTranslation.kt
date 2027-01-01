package com.livecaption.app.service

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.SpeechSegment
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.repository.CaptionRepository
import com.livecaption.app.metrics.SessionMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps optional partial work outside the final translation path until its debounce expires. */
internal class CaptionTranslation(
    private val engine: TextTranslationEngine,
    private val repository: CaptionRepository,
    private val metrics: SessionMetrics?,
    private val scope: CoroutineScope
) {
    private data class Work(
        val caption: Caption,
        val publishedNanos: Long,
        val endpointNanos: Long,
        val segment: SpeechSegment?
    )

    private val queue = CoalescingQueue<Work>(
        AppConfig.TRANSLATION_QUEUE_CAPACITY, metrics, "translation",
        isPartial = { !it.caption.isFinal },
        prioritizeFinals = true,
        maxBytes = AppConfig.TRANSLATION_QUEUE_MAX_BYTES,
        bytesOf = {
            it.caption.originalText.length * Char.SIZE_BYTES + (it.segment?.samples?.size ?: 0) * AppConfig.BYTES_PER_SAMPLE
        }
    ) { it.caption.segmentId }
    private val lock = Any()
    private var debounce: Job? = null
    private var activePartial: Job? = null
    @Volatile private var latestPartial: Work? = null
    private var lastTranslation: Pair<String, String>? = null

    suspend fun submit(caption: Caption, published: Long, translatePartials: Boolean, segment: SpeechSegment? = null) {
        val work = Work(caption, published, segment?.endpointNanos ?: 0L,
            segment.takeIf { engine.requiresAudio })
        val accepted = synchronized(lock) {
            invalidatePartial(cancelInFlight = caption.isFinal)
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

    private fun invalidatePartial(cancelInFlight: Boolean = true) {
        if (debounce?.isActive == true) metrics?.count("translation_partial_debounce_cancelled")
        debounce?.cancel()
        debounce = null
        latestPartial = null
        queue.discardPartials()
        if (cancelInFlight) activePartial?.cancel()
    }

    suspend fun run(warmUp: Boolean) {
        if (warmUp) {
            val started = metrics?.now() ?: 0L
            try {
                engine.prepare()
                metrics?.elapsed("translation_model_load_ms", started)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Preserve captioning and let the next translation request retry initialization.
                metrics?.count("translation_model_load_failed")
            }
        }
        queue.items.collect { work ->
            if (work.caption.isFinal) translate(work)
            else translatePartial(work)
        }
    }

    private suspend fun translatePartial(work: Work) = coroutineScope {
        val job = launch(start = CoroutineStart.LAZY) { translate(work) }
        synchronized(lock) {
            if (latestPartial === work) activePartial = job else job.cancel()
        }
        try {
            job.start()
            // Cancelling obsolete optional work must not cancel the final translation worker.
            job.join()
        } finally {
            synchronized(lock) { if (activePartial === job) activePartial = null }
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
            val cached = lastTranslation?.takeIf { !engine.requiresAudio && it.first == caption.originalText }
            val translated = if (engine.requiresAudio) {
                engine.translate(caption.originalText, requireNotNull(work.segment) { "Missing phrase audio" })
            } else cached?.second ?: engine.translate(caption.originalText)
            if (!engine.requiresAudio && translated.isNotBlank()) lastTranslation = caption.originalText to translated
            metrics?.elapsed("translation_request_ms", start)
            if (isCurrent(work)) {
                val status = if (translated.isBlank()) TranslationStatus.FAILED else TranslationStatus.COMPLETED
                update(work, translated, status)
                if (caption.isFinal && status == TranslationStatus.COMPLETED) {
                    metrics?.elapsed("final_caption_to_translation_ms", work.publishedNanos)
                    metrics?.elapsed("endpoint_to_translation_ms", work.endpointNanos)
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
