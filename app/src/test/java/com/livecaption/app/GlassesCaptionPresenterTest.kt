package com.livecaption.app

import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.glasses.GlassesDisplay
import com.livecaption.app.service.GlassesDisplayMode
import com.livecaption.app.service.GlassesDisplayPolicy
import com.livecaption.app.service.GlassesCaptionPresenter
import com.livecaption.app.metrics.SessionMetrics
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@kotlinx.coroutines.ExperimentalCoroutinesApi
class GlassesCaptionPresenterTest {

    private class RecordingDisplay : GlassesDisplay {
        val shown = mutableListOf<String>()
        var cleared = 0

        override suspend fun show(text: String): Result<Unit> {
            shown += text
            return Result.success(Unit)
        }

        override suspend fun clear(): Result<Unit> {
            cleared++
            return Result.success(Unit)
        }
    }

    private fun caption(
        sessionId: String = "s1",
        segmentId: String = "seg1",
        revision: Int = 1,
        original: String = "Waar is het station?",
        translation: String? = "Where is the station?",
        isFinal: Boolean = false,
        status: TranslationStatus = TranslationStatus.COMPLETED
    ) = Caption(
        sessionId = sessionId,
        segmentId = segmentId,
        revision = revision,
        createdAtMs = revision.toLong(),
        updatedAtMs = revision.toLong(),
        originalText = original,
        translatedText = translation,
        sourceLanguage = Language.DUTCH,
        targetLanguage = Language.ENGLISH,
        isFinal = isFinal,
        translationStatus = status
    )

    @Test
    fun showsTranslationAndRejectsStaleRevision() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(repository, display, this)

        presenter.start()
        repository.upsertCaption(caption(revision = 2, translation = "Where is the station?"))
        repository.upsertCaption(caption(revision = 1, translation = "Stale"))
        advanceUntilIdle()
        presenter.stop()

        assertTrue(display.shown.isNotEmpty())
        assertEquals("Where is the station?", display.shown.last())
        assertTrue(display.cleared >= 1)
    }

    @Test
    fun clearOnNewSessionAndFinalTranslation() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(repository, display, this)

        presenter.start()
        repository.upsertCaption(caption(sessionId = "s1", isFinal = true))
        advanceUntilIdle()
        presenter.beginSession("s2")
        advanceUntilIdle()
        presenter.stop()

        assertTrue(display.cleared >= 1)
        assertEquals("Where is the station?", display.shown.last())
    }

    @Test
    fun canRestartAfterStop() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(repository, display, this)

        presenter.start()
        presenter.stop()
        presenter.start()
        repository.upsertCaption(caption(revision = 3, translation = "Restarted"))
        advanceUntilIdle()
        presenter.stop()

        assertEquals("Restarted", display.shown.last())
    }

    @Test
    fun translationOnlyDropsOriginalText() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository,
            display,
            this,
            policy = GlassesDisplayPolicy(mode = GlassesDisplayMode.TRANSLATION_ONLY)
        )

        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(isFinal = true))
        advanceUntilIdle()
        presenter.stop()

        assertEquals("Where is the station?", display.shown.last())
    }

    @Test
    fun originalOnlyNeverShowsTranslation() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository,
            display,
            this,
            policy = GlassesDisplayPolicy(mode = GlassesDisplayMode.ORIGINAL_ONLY)
        )

        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(isFinal = true))
        advanceUntilIdle()
        presenter.stop()

        assertEquals("Waar is het station?", display.shown.last())
    }

    @Test
    fun bilingualLayoutUsesExplicitLanguageLabels() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository,
            display,
            this,
            policy = GlassesDisplayPolicy(mode = GlassesDisplayMode.ORIGINAL_AND_TRANSLATION)
        )

        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(isFinal = true))
        advanceUntilIdle()
        presenter.stop()

        assertEquals(
            "NL: Waar is het station?\nEN: Where is the station?",
            display.shown.last()
        )
    }

    @Test
    fun staleSessionAndRevisionCannotReplaceLatest() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(repository, display, this)

        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(sessionId = "old", revision = 99, translation = "old"))
        repository.upsertCaption(caption(sessionId = "s1", revision = 5, translation = "new"))
        repository.upsertCaption(caption(sessionId = "s1", revision = 4, translation = "late stale"))
        advanceUntilIdle()
        presenter.stop()

        assertEquals("new", display.shown.last())
    }

    @Test
    fun textPolicyWrapsAndTruncatesWithinDeviceLimits() = runTest {
        val policy = GlassesDisplayPolicy(
            maxCharacters = 24,
            maxLines = 2
        )

        val result = policy.format(
            original = "Waar is het grote centrale station",
            translation = "Where is the central station",
            sourceLanguage = "NL",
            targetLanguage = "EN"
        )

        assertTrue(result.length <= 24)
        assertTrue(result.lines().size <= 2)
    }

    @Test
    fun finalHoldSuppressesImmediatePartialReplacement() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository,
            display,
            this,
            policy = GlassesDisplayPolicy(finalHoldMs = 500L, updateIntervalMs = 0),
            nowMs = { testScheduler.currentTime }
        )

        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(revision = 1, isFinal = true, translation = "stable"))
        advanceUntilIdle()
        val shownAfterFinal = display.shown.last()

        repository.upsertCaption(caption(segmentId = "seg2", revision = 2,
            isFinal = false, translation = "partial"))
        runCurrent()
        advanceTimeBy(499)
        runCurrent()

        assertEquals(shownAfterFinal, display.shown.last())
        advanceTimeBy(1)
        runCurrent()
        assertEquals("partial", display.shown.last())
        presenter.stop()
    }

    @Test
    fun throttledPartialIsShownWhenUpdateIntervalExpires() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(updateIntervalMs = 200, finalHoldMs = 0),
            nowMs = { testScheduler.currentTime }
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(revision = 1, translation = "First"))
        runCurrent()

        advanceTimeBy(40)
        repository.upsertCaption(caption(revision = 2, translation = "Latest"))
        runCurrent()
        assertEquals("First", display.shown.last())
        advanceTimeBy(160)
        runCurrent()

        assertEquals("Latest", display.shown.last())
        presenter.stop()
    }

    @Test
    fun newSessionDoesNotInheritPreviousFinalHold() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(finalHoldMs = 500),
            nowMs = { testScheduler.currentTime }
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(sessionId = "s1", isFinal = true))
        runCurrent()

        presenter.beginSession("s2")
        repository.upsertCaption(caption(sessionId = "s2", segmentId = "seg2",
            translation = "New session"))
        runCurrent()

        assertEquals("New session", display.shown.last())
        presenter.stop()
    }

    @Test
    fun newerPhraseWinsWhenCaptionsShareCreationTime() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(updateIntervalMs = 0, finalHoldMs = 0)
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(segmentId = "old", translation = "Old", isFinal = true)
            .copy(createdAtMs = 100))
        advanceUntilIdle()
        repository.upsertCaption(caption(segmentId = "new", translation = "New")
            .copy(createdAtMs = 100))
        advanceUntilIdle()
        presenter.stop()

        assertEquals("New", display.shown.last())
    }

    @Test
    fun displayTimeoutReportsFailureWithoutBlockingStop() = runTest {
        val repository = InMemoryCaptionRepository()
        val errors = mutableListOf<String>()
        val display = object : GlassesDisplay {
            override suspend fun show(text: String): Result<Unit> {
                delay(10_000)
                return Result.success(Unit)
            }
            override suspend fun clear(): Result<Unit> = Result.success(Unit)
        }
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(writeTimeoutMs = 50),
            onDisplayFailure = errors::add
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption())
        advanceUntilIdle()
        presenter.stop()

        assertTrue(errors.any { it.contains("timed out") })
    }

    @Test
    fun failedWriteCanRecoverOnNextCaption() = runTest {
        val repository = InMemoryCaptionRepository()
        val errors = mutableListOf<String>()
        var recovered = 0
        var writes = 0
        val display = object : GlassesDisplay {
            override suspend fun show(text: String): Result<Unit> {
                writes++
                return if (writes == 1) Result.failure(IllegalStateException("Link busy"))
                else Result.success(Unit)
            }
            override suspend fun clear(): Result<Unit> = Result.success(Unit)
        }
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(updateIntervalMs = 0, finalHoldMs = 500),
            onDisplayFailure = errors::add,
            onDisplayRecovered = { recovered++ },
            nowMs = { testScheduler.currentTime }
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(revision = 1, isFinal = true))
        runCurrent()
        repository.upsertCaption(caption(segmentId = "seg2", revision = 2))
        runCurrent()
        presenter.stop()

        assertEquals(2, writes)
        assertTrue(errors.single().contains("Link busy"))
        assertEquals(1, recovered)
    }

    @Test
    fun recordsSourceAndTranslationLatencyOnTheLens() = runTest {
        val repository = InMemoryCaptionRepository()
        val display = RecordingDisplay()
        val summaries = mutableListOf<String>()
        var nowNanos = 1_000_000_000L
        val metrics = SessionMetrics({ true }, summaries::add, { nowNanos })
        metrics.start()
        val presenter = GlassesCaptionPresenter(
            repository, display, this,
            policy = GlassesDisplayPolicy(updateIntervalMs = 0, finalHoldMs = 0),
            metrics = metrics,
            nowMs = { nowNanos / 1_000_000L }
        )
        presenter.beginSession("s1")
        presenter.start()
        repository.upsertCaption(caption(translation = null, status = TranslationStatus.PENDING)
            .copy(speechStartedNanos = nowNanos - 100_000_000L))
        advanceUntilIdle()

        nowNanos += 200_000_000L
        repository.upsertCaption(caption(revision = 2, isFinal = true)
            .copy(speechStartedNanos = 900_000_000L, endpointNanos = nowNanos - 50_000_000L))
        advanceUntilIdle()
        presenter.stop()
        metrics.finish("s1")

        fun p50(name: String) = summaries.single { "metric=$name " in it }
            .substringAfter("p50=").substringBefore(' ').toLong()
        assertEquals(100L, p50("speech_start_to_first_lens_caption_ms"))
        assertEquals(50L, p50("endpoint_to_lens_translation_ms"))
    }
}
