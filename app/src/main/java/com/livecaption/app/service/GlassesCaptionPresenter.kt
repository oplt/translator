package com.livecaption.app.service

import com.livecaption.app.domain.glasses.GlassesDisplay
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.repository.CaptionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import com.livecaption.app.metrics.SessionMetrics
import java.util.concurrent.ConcurrentHashMap

enum class GlassesDisplayMode {
    TRANSLATION_ONLY,
    ORIGINAL_ONLY,
    ORIGINAL_AND_TRANSLATION
}

data class GlassesDisplayPolicy(
    val mode: GlassesDisplayMode = GlassesDisplayMode.TRANSLATION_ONLY,
    val maxCharacters: Int = 160,
    val maxLines: Int = 4,
    val updateIntervalMs: Long = 120L,
    val finalHoldMs: Long = 1_200L,
    val writeTimeoutMs: Long = 2_000L
) {
    fun format(
        original: String,
        translation: String?,
        sourceLanguage: String = "NL",
        targetLanguage: String = "EN"
    ): String {
        val source = original.normalizeDisplayText()
        val target = translation?.normalizeDisplayText()
        val text = when (mode) {
            GlassesDisplayMode.ORIGINAL_ONLY -> source
            GlassesDisplayMode.ORIGINAL_AND_TRANSLATION ->
                if (target.isNullOrBlank()) "$sourceLanguage: $source" else "$sourceLanguage: $source\n$targetLanguage: $target"
            GlassesDisplayMode.TRANSLATION_ONLY ->
                target?.takeIf { it.isNotBlank() } ?: source
        }
        return text.wrap(maxCharacters, maxLines)
    }

    private fun String.normalizeDisplayText(): String =
        replace(Regex("[\\t\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun String.wrap(characterLimit: Int, lineLimit: Int): String {
        if (isEmpty() || characterLimit <= 0 || lineLimit <= 0) return ""
        if (contains('\n')) {
            val lines = split('\n').take(lineLimit)
            val wrapped = lines.joinToString("\n") { line ->
                line.wrap(characterLimit, 1)
            }
            val result = wrapped.truncateCodePoints(characterLimit).trimEnd()
            return result
        }
        val words = split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (candidate.codePointCount(0, candidate.length) <= characterLimit) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines += current
                if (lines.size >= lineLimit) break
                current = word.truncateCodePoints(characterLimit)
            }
            if (lines.size >= lineLimit) break
        }
        if (lines.size < lineLimit && current.isNotEmpty()) lines += current
        var result = lines.take(lineLimit).joinToString("\n")
        if (result.codePointCount(0, result.length) > characterLimit) {
            result = result.truncateCodePoints(characterLimit).trimEnd()
        }
        return result
    }

    private fun String.truncateCodePoints(limit: Int): String {
        if (limit <= 0) return ""
        var codeUnits = 0
        var codePoints = 0
        val iterator = codePoints().iterator()
        while (iterator.hasNext()) {
            val codePoint = iterator.next()
            val charCount = Character.charCount(codePoint)
            if (codePoints >= limit) break
            codeUnits += charCount
            codePoints++
        }
        return substring(0, codeUnits)
    }
}

class GlassesCaptionPresenter(
    private val repository: CaptionRepository,
    private val display: GlassesDisplay,
    private val scope: CoroutineScope,
    private val policy: GlassesDisplayPolicy = GlassesDisplayPolicy(),
    private val metrics: SessionMetrics? = null,
    private val onDisplayFailure: (String) -> Unit = {},
    private val onDisplayRecovered: () -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private var updates: Channel<CaptionUpdate>? = null
    private val revisions = ConcurrentHashMap<String, Int>()
    private val measuredCaptions = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var activeSessionId: String? = null
    private var collectorJob: Job? = null
    private var displayJob: Job? = null
    @Volatile private var lastPartialWriteMs: Long? = null
    @Volatile private var lastFinalWriteMs: Long? = null
    @Volatile private var finalHoldUntilMs: Long? = null

    @Synchronized
    fun start() {
        if (collectorJob?.isActive == true) return
        resetWriteTiming()
        val updateChannel = Channel<CaptionUpdate>(Channel.CONFLATED)
        updates = updateChannel
        updateChannel.trySend(CaptionUpdate(null))
        collectorJob = scope.launch {
            repository.captions.collectLatest { captions ->
                val caption = latestCaption(captions)
                updateChannel.trySend(CaptionUpdate(caption))
            }
        }
        displayJob = scope.launch {
            for (update in updateChannel) {
                if (update.caption == null) {
                    writeDisplay("clear") { display.clear() }
                    continue
                }
                var now = nowMs()
                if (!update.caption.isFinal) {
                    val holdUntil = finalHoldUntilMs
                    if (holdUntil != null && now < holdUntil) {
                        val remaining = holdUntil - now
                        delay(remaining.coerceAtLeast(0L))
                        val latest = latestCaption(repository.captions.value)
                        if (latest == null || latest.isFinal) continue
                        if (latest.sessionId != update.caption.sessionId ||
                            latest.segmentId != update.caption.segmentId ||
                            latest.revision != update.caption.revision
                        ) continue
                        now = nowMs()
                    }
                    lastPartialWriteMs?.let { previous ->
                        val remaining = policy.updateIntervalMs - (now - previous)
                        if (remaining > 0) delay(remaining)
                    }
                }
                val lastFinal = lastFinalWriteMs
                if (update.caption.isFinal && lastFinal != null &&
                    now - lastFinal < policy.finalHoldMs
                ) {
                    val remaining = policy.finalHoldMs - (now - lastFinal)
                    delay(remaining.coerceAtLeast(0L))
                }
                val latest = latestCaption(repository.captions.value)
                if (latest == null ||
                    latest.sessionId != update.caption.sessionId ||
                    latest.segmentId != update.caption.segmentId ||
                    latest != update.caption
                ) continue
                if (!publish(update.caption)) continue
                if (activeSessionId != null && update.caption.sessionId != activeSessionId) continue
                val nowWritten = nowMs()
                if (update.caption.isFinal) {
                    metrics?.sample(
                        "lens_final_update_ms",
                        (System.currentTimeMillis() - update.caption.createdAtMs).coerceAtLeast(0L)
                    )
                } else {
                    metrics?.count("lens_partial_updates")
                }
                measureLensLatency(update.caption)
                if (update.caption.isFinal) {
                    lastFinalWriteMs = nowWritten
                    finalHoldUntilMs = nowWritten + policy.finalHoldMs
                }
                else lastPartialWriteMs = nowWritten
            }
        }
    }

    fun beginSession(sessionId: String) {
        activeSessionId = sessionId
        revisions.clear()
        measuredCaptions.clear()
        resetWriteTiming()
        updates?.trySend(CaptionUpdate(null))
    }

    suspend fun stop() {
        collectorJob?.cancel()
        displayJob?.cancel()
        collectorJob?.join()
        displayJob?.join()
        updates?.cancel()
        updates = null
        writeDisplay("clear") { display.clear() }
    }

    private suspend fun publish(caption: Caption): Boolean {
        if (activeSessionId != null && caption.sessionId != activeSessionId) return false
        val key = "${caption.sessionId}:${caption.segmentId}"
        val previous = revisions[key]
        if (previous != null && caption.revision < previous) return false
        revisions[key] = caption.revision
        if (revisions.size > 500) {
            val oldest = revisions.entries.firstOrNull()?.key
            if (oldest != null) revisions.remove(oldest)
        }

        val text = policy.format(
            original = caption.originalText,
            translation = caption.translatedText
                ?.takeIf { caption.translationStatus == TranslationStatus.COMPLETED },
            sourceLanguage = caption.sourceLanguage.bcp47Tag
                .substringBefore('-')
                .uppercase()
                .let { if (it == "NL") "NL" else it },
            targetLanguage = caption.targetLanguage.bcp47Tag
                .substringBefore('-')
                .uppercase()
        )
        return text.isNotBlank() && writeDisplay("write") { display.show(text) }
    }

    private fun latestCaption(captions: List<Caption>): Caption? =
        captions.lastOrNull { activeSessionId == null || it.sessionId == activeSessionId }

    private fun resetWriteTiming() {
        lastPartialWriteMs = null
        lastFinalWriteMs = null
        finalHoldUntilMs = null
    }

    private fun measureLensLatency(caption: Caption) {
        val key = "${caption.sessionId}:${caption.segmentId}"
        val hasTranslation = caption.translationStatus == TranslationStatus.COMPLETED &&
            !caption.translatedText.isNullOrBlank()
        if ((policy.mode != GlassesDisplayMode.TRANSLATION_ONLY || !hasTranslation) &&
            measuredCaptions.add("source:$key")
        ) {
            metrics?.elapsed("speech_start_to_first_lens_caption_ms", caption.speechStartedNanos)
        }
        if (caption.isFinal && hasTranslation && policy.mode != GlassesDisplayMode.ORIGINAL_ONLY &&
            measuredCaptions.add("translation:$key")
        ) {
            metrics?.elapsed("endpoint_to_lens_translation_ms", caption.endpointNanos)
        }
        if (measuredCaptions.size > 1_000) {
            measuredCaptions.firstOrNull()?.let(measuredCaptions::remove)
        }
    }

    private suspend fun writeDisplay(
        action: String,
        operation: suspend () -> Result<Unit>
    ): Boolean {
        val result = try {
            withTimeoutOrNull(policy.writeTimeoutMs) {
                operation()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        when {
            result == null -> onDisplayFailure("Glasses display $action timed out")
            result.isFailure -> onDisplayFailure(
                "Glasses display $action failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}"
            )
            action == "write" -> onDisplayRecovered()
        }
        return result?.isSuccess == true
    }

    private data class CaptionUpdate(val caption: Caption?)
}
