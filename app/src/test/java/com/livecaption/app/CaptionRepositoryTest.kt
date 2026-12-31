package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CaptionRepositoryTest {

    private lateinit var repository: InMemoryCaptionRepository

    @Before
    fun setUp() {
        repository = InMemoryCaptionRepository()
    }

    private fun caption(
        sessionId: String = "s1",
        segmentId: String = "seg1",
        revision: Int = 0,
        text: String = "hallo",
        isFinal: Boolean = false,
        translated: String? = null,
        status: TranslationStatus = TranslationStatus.NOT_REQUESTED
    ) = Caption(
        sessionId = sessionId,
        segmentId = segmentId,
        revision = revision,
        createdAtMs = 0L,
        updatedAtMs = 0L,
        originalText = text,
        translatedText = translated,
        sourceLanguage = Language.DUTCH,
        targetLanguage = Language.ENGLISH,
        isFinal = isFinal,
        translationStatus = status
    )

    @Test
    fun atomicUpsertReplacesSameSegment() = runBlocking {
        repository.upsertCaption(caption(revision = 0, text = "hallo"))
        repository.upsertCaption(caption(revision = 1, text = "hallo wereld"))
        val stored = repository.captions.value.single()
        assertEquals(1, stored.revision)
        assertEquals("hallo wereld", stored.originalText)
    }

    @Test
    fun staleRevisionIsRejected() = runBlocking {
        repository.upsertCaption(caption(revision = 5, text = "nieuw"))
        repository.upsertCaption(caption(revision = 3, text = "oud"))
        assertEquals(5, repository.captions.value.single().revision)
        assertEquals("nieuw", repository.captions.value.single().originalText)
    }

    @Test
    fun emptyFinalRetractionOnlyRemovesAnOlderPartialInTheSameSession() = runBlocking {
        repository.upsertCaption(caption(revision = 3))
        repository.upsertCaption(caption(sessionId = "s2", revision = 0))
        repository.discardPartial("s1", "seg1", 2)
        repository.discardPartial("s1", "seg1", 3)
        assertTrue(repository.isRevisionCurrent("s1", "seg1", 3))

        repository.discardPartial("s1", "seg1", 4)

        assertFalse(repository.isRevisionCurrent("s1", "seg1", 3))
        assertEquals("s2", repository.captions.value.single().sessionId)
    }

    @Test
    fun emptyFinalRetractionPreservesFinalizedCaptionAndItsTranslation() = runBlocking {
        repository.upsertCaption(caption(
            revision = 1, isFinal = true, translated = "hello", status = TranslationStatus.COMPLETED
        ))

        repository.discardPartial("s1", "seg1", 2)

        assertEquals("hallo", repository.captions.value.single().originalText)
        assertEquals("hello", repository.captions.value.single().translatedText)
    }

    @Test
    fun finalizedHistoryIsBounded() = runBlocking {
        for (i in 0 until AppConfig.MAX_CAPTION_HISTORY_SIZE + 25) {
            repository.upsertCaption(
                caption(segmentId = "seg$i", revision = 0, text = "t$i", isFinal = true)
            )
        }
        assertEquals(AppConfig.MAX_CAPTION_HISTORY_SIZE, repository.captions.value.size)
    }

    @Test
    fun finalizedSourceRejectsLaterPartialOrFinal() = runBlocking {
        repository.upsertCaption(caption(revision = 1, text = "final", isFinal = true))
        repository.upsertCaption(caption(revision = 2, text = "late partial"))
        repository.upsertCaption(caption(revision = 3, text = "late final", isFinal = true))
        assertEquals("final", repository.captions.value.single().originalText)
        assertTrue(repository.captions.value.single().isFinal)
    }

    @Test
    fun partialHistoryIsAlsoBounded() = runBlocking {
        repeat(AppConfig.MAX_CAPTION_HISTORY_SIZE + 25) {
            repository.upsertCaption(caption(segmentId = "partial$it"))
        }
        assertEquals(AppConfig.MAX_CAPTION_HISTORY_SIZE, repository.captions.value.size)
    }

    @Test
    fun sessionIsolationKeepsCaptionsSeparate() = runBlocking {
        repository.upsertCaption(caption(sessionId = "s1", segmentId = "a", text = "een", isFinal = true))
        repository.upsertCaption(caption(sessionId = "s2", segmentId = "b", text = "twee", isFinal = true))
        repository.resetSession("s1")
        assertEquals(1, repository.captions.value.size)
        assertEquals("s2", repository.captions.value.single().sessionId)
    }

    @Test
    fun finalCaptionProtectsTranslationFromPendingOverwrite() = runBlocking {
        val final = caption(
            revision = 2, text = "hallo", isFinal = true,
            translated = "hello", status = TranslationStatus.COMPLETED
        )
        repository.upsertCaption(final)
        repository.updateTranslation("s1", "seg1", 2, "", TranslationStatus.PENDING)
        assertEquals("hello", repository.captions.value.single().translatedText)
        assertEquals(TranslationStatus.COMPLETED, repository.captions.value.single().translationStatus)
    }

    @Test
    fun staleTranslationRevisionIsRejected() = runBlocking {
        repository.upsertCaption(caption(revision = 5, text = "hallo", isFinal = true))
        repository.updateTranslation("s1", "seg1", 4, "STALE", TranslationStatus.COMPLETED)
        assertNull(repository.captions.value.single().translatedText)
    }

    @Test
    fun concurrentTranslationUpdatesAreSerialized() = runBlocking {
        repository.upsertCaption(caption(revision = 1, text = "hallo", isFinal = true))
        val jobs = (1..50).map { i ->
            async(Dispatchers.Default) {
                repository.updateTranslation("s1", "seg1", 1, "t$i", TranslationStatus.COMPLETED)
            }
        }
        jobs.awaitAll()
        val stored = repository.captions.value.single()
        assertEquals(TranslationStatus.COMPLETED, stored.translationStatus)
        assertTrue(stored.translatedText!!.startsWith("t"))
    }

    @Test
    fun clearHistoryRemovesAllCaptions() = runBlocking {
        repository.upsertCaption(caption(segmentId = "a", isFinal = true))
        repository.upsertCaption(caption(segmentId = "b", isFinal = true))
        repository.clearHistory()
        assertTrue(repository.captions.value.isEmpty())
    }

    @Test
    fun sessionStateAndAudioLevelAreObservable() {
        repository.setSessionState(SessionState.Listening)
        repository.setAudioLevel(0.42f)
        assertEquals(SessionState.Listening, repository.sessionState.value)
        assertEquals(0.42f, repository.audioLevel.value, 0.0001f)
    }

    @Test
    fun isRevisionCurrentReflectsActivePartialsAndFinalizedHistory() = runBlocking {
        assertFalse(repository.isRevisionCurrent("s1", "seg1", 0))
        repository.upsertCaption(caption(revision = 0, text = "hal"))
        assertTrue(repository.isRevisionCurrent("s1", "seg1", 0))

        repository.upsertCaption(caption(revision = 1, text = "hallo", isFinal = true))
        assertFalse(repository.isRevisionCurrent("s1", "seg1", 0))
        assertTrue(repository.isRevisionCurrent("s1", "seg1", 1))

        repository.resetSession("s1")
        assertFalse(repository.isRevisionCurrent("s1", "seg1", 1))
    }

    @Test
    fun publicationPreservesCreatedOrderForFastPathAndOutOfOrderSegments() = runBlocking {
        repository.upsertCaption(caption(segmentId = "a", isFinal = true).copy(createdAtMs = 100L))
        repository.upsertCaption(caption(segmentId = "b", isFinal = true).copy(createdAtMs = 300L))
        repository.upsertCaption(caption(segmentId = "c", isFinal = true).copy(createdAtMs = 200L))
        repository.upsertCaption(caption(segmentId = "p", isFinal = false).copy(createdAtMs = 400L))
        assertEquals(listOf("a", "c", "b", "p"), repository.captions.value.map { it.segmentId })
    }
}
