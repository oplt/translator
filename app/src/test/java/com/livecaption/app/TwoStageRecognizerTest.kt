package com.livecaption.app

import com.livecaption.app.data.speech.TwoStageRecognizer
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.RecognitionResult
import com.livecaption.app.domain.model.SpeechSegment
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.service.CaptionPipeline
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test

class TwoStageRecognizerTest {
    private class Fake(private val text: String) : SpeechRecognizer {
        var prepares = 0
        var releases = 0
        val segments = mutableListOf<SpeechSegment>()
        override suspend fun prepare(language: Language) { prepares++ }
        override suspend fun recognize(segment: SpeechSegment): RecognitionResult {
            segments += segment
            return RecognitionResult(segment.sessionId, segment.segmentId, segment.revision, text,
                segment.startTimestampMs, segment.endTimestampMs, Language.DUTCH, segment.isFinal)
        }
        override fun supportedLanguages() = listOf(Language.DUTCH)
        override suspend fun release() { releases++ }
    }

    @Test
    fun routesFullFinalAudioToQualityModelAndPreparesItOnlyOnce() = runBlocking {
        val fast = Fake("partial")
        val quality = Fake("final")
        val recognizer = TwoStageRecognizer(fast, quality)
        val partial = SpeechSegment("s", "id", 0, shortArrayOf(1, 2), 0, 10, false)
        val final = partial.copy(revision = 1, samples = shortArrayOf(1, 2, 3), isFinal = true)
        recognizer.prepare(Language.DUTCH)
        assertEquals(0, quality.prepares)
        assertEquals("partial", recognizer.recognize(partial).text)
        assertEquals("final", recognizer.recognize(final).text)
        recognizer.recognize(final.copy(revision = 2))
        assertSame(final, quality.segments.first())
        assertEquals(1, quality.prepares)
        assertEquals(listOf(partial), fast.segments)
        recognizer.release()
        assertEquals(1, fast.releases)
        assertEquals(1, quality.releases)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun pipelineTranslatesQualityFinalText() = runTest {
        val fast = Fake("partial")
        val quality = Fake("quality final")
        val repository = InMemoryCaptionRepository()
        val inputs = mutableListOf<String>()
        val pipeline = CaptionPipeline(
            segmentSource = { session -> flowOf(SpeechSegment(session, "id", 0, shortArrayOf(1), 0, 10, true)) },
            stopCapture = {}, recognizer = TwoStageRecognizer(fast, quality),
            stabilizer = CaptionStabilizer(), translator = TextTranslationEngine { inputs += it; "translated" },
            captionRepository = repository, settingsProvider = { UserSettings.DEFAULT }, scope = this
        )
        pipeline.start()
        advanceUntilIdle()
        assertEquals(listOf("quality final"), inputs)
        assertEquals("translated", repository.captions.value.single().translatedText)
    }
}
