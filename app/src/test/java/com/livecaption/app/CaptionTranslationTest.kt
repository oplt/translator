package com.livecaption.app

import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.service.CaptionTranslation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CaptionTranslationTest {
    private fun caption(revision: Int, text: String = "hallo", final: Boolean = false) = Caption(
        "session", "segment", revision, 0, 0, text, null, Language.DUTCH, Language.ENGLISH,
        final, if (final) TranslationStatus.PENDING else TranslationStatus.NOT_REQUESTED
    )

    @Test
    fun finalDoesNotWaitForObsoletePartialTranslation() = runTest {
        val repository = InMemoryCaptionRepository()
        val worker = CaptionTranslation(TextTranslationEngine { text ->
            if (text == "hallo") delay(20_000)
            "hello world"
        }, repository, null, this)
        val job = launch { worker.run(warmUp = false) }
        val partial = caption(0)
        repository.upsertCaption(partial)
        worker.submit(partial, 0, true)
        advanceTimeBy(401)
        assertEquals(TranslationStatus.PENDING, repository.captions.value.single().translationStatus)

        worker.supersedePartial()
        val final = caption(1, "hallo wereld", final = true)
        repository.upsertCaption(final)
        worker.submit(final, 0, true)
        worker.close()
        runCurrent()

        assertEquals("hello world", repository.captions.value.single().translatedText)
        assertTrue("Final should finish without the 20 second partial", job.isCompleted)
    }

    @Test
    fun unchangedFinalReusesSuccessfulPartialTranslation() = runTest {
        val repository = InMemoryCaptionRepository()
        val worker = CaptionTranslation(TextTranslationEngine {
            delay(100)
            "hello"
        }, repository, null, this)
        launch { worker.run(warmUp = false) }
        val partial = caption(0)
        repository.upsertCaption(partial)
        worker.submit(partial, 0, true)
        advanceTimeBy(501)
        assertEquals("hello", repository.captions.value.single().translatedText)

        val final = caption(1, final = true)
        repository.upsertCaption(final)
        worker.submit(final, 0, true)
        worker.close()
        runCurrent()

        assertEquals(TranslationStatus.COMPLETED, repository.captions.value.single().translationStatus)
        assertEquals("hello", repository.captions.value.single().translatedText)
    }

    @Test
    fun failedPartialIsRetriedForUnchangedFinal() = runTest {
        val repository = InMemoryCaptionRepository()
        var fail = true
        val worker = CaptionTranslation(TextTranslationEngine {
            if (fail) error("Renderer unavailable")
            "hello"
        }, repository, null, this)
        launch { worker.run(warmUp = false) }
        val partial = caption(0)
        repository.upsertCaption(partial)
        worker.submit(partial, 0, true)
        advanceTimeBy(401)
        assertEquals(TranslationStatus.FAILED, repository.captions.value.single().translationStatus)

        fail = false
        val final = caption(1, final = true)
        repository.upsertCaption(final)
        worker.submit(final, 0, true)
        worker.close()
        advanceUntilIdle()

        assertEquals("hello", repository.captions.value.single().translatedText)
    }
}
