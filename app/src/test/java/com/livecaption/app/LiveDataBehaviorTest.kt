package com.livecaption.app

import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.TranslationStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveDataBehaviorTest {

    @Test
    fun captionsRemainOnlyInMemoryAndHistoryIsNotExpanded() = runTest {
        val repository = InMemoryCaptionRepository()
        repeat(600) { index ->
            repository.upsertCaption(
                Caption(
                    sessionId = "session",
                    segmentId = "segment-$index",
                    revision = 0,
                    createdAtMs = index.toLong(),
                    updatedAtMs = index.toLong(),
                    originalText = "t$index",
                    translatedText = null,
                    sourceLanguage = Language.DUTCH,
                    targetLanguage = Language.ENGLISH,
                    isFinal = true,
                    translationStatus = TranslationStatus.NOT_REQUESTED
                )
            )
        }

        assertEquals(500, repository.captions.value.size)
    }

    @Test
    fun clearHistoryRemovesAllInMemoryCaptions() = runTest {
        val repository = InMemoryCaptionRepository()
        repository.upsertCaption(
            Caption(
                sessionId = "session",
                segmentId = "segment",
                revision = 0,
                createdAtMs = 0,
                updatedAtMs = 0,
                originalText = "hallo",
                translatedText = "hello",
                sourceLanguage = Language.DUTCH,
                targetLanguage = Language.ENGLISH,
                isFinal = true,
                translationStatus = TranslationStatus.COMPLETED
            )
        )

        repository.clearHistory()

        assertEquals(0, repository.captions.value.size)
    }
}
