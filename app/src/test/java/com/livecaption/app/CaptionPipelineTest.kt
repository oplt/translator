package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.SpeechTranslationEngine
import com.livecaption.app.domain.model.*
import com.livecaption.app.service.CaptionPipeline
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CaptionPipelineTest {
    private class Engine : SpeechRecognizer, SpeechTranslationEngine {
        var released = 0
        var active = 0
        var maxActive = 0
        var preparationDelay = 0L
        var recognitionDelay = 0L
        var translationDelay = 0L
        override suspend fun prepare(language: Language) { delay(preparationDelay) }
        override suspend fun recognize(segment: SpeechSegment): RecognitionResult {
            active++
            maxActive = maxOf(maxActive, active)
            try {
                delay(recognitionDelay)
                return RecognitionResult(segment.sessionId, segment.segmentId, segment.revision,
                    "hallo ${segment.revision}", segment.startTimestampMs, segment.endTimestampMs, Language.DUTCH, segment.isFinal)
            } finally { active-- }
        }
        override suspend fun translate(segment: SpeechSegment, source: Language, target: Language): String {
            delay(translationDelay)
            return "hello ${segment.revision}"
        }
        override fun supportedLanguages() = Language.ALL
        override suspend fun release() { released++ }
    }
    private fun segment(session: String, id: String = "a", revision: Int = 0, final: Boolean = true) =
        SpeechSegment(session, id, revision, ShortArray(512), 0, 32, final)

    private fun pipeline(scope: CoroutineScope, repo: InMemoryCaptionRepository, engine: Engine,
        source: (String) -> Flow<SpeechSegment>, stop: () -> Unit = {}) = CaptionPipeline(
        source, stop, engine, CaptionStabilizer(), engine, repo, { UserSettings.DEFAULT.copy(translatePartials = true) }, scope)

    @Test
    fun realPipelineCapturesOnceAndTranslatesFinal() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        var collectors = 0
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            collectors++
            emit(segment(session))
        } })
        pipeline.start()
        advanceUntilIdle()
        assertEquals(1, collectors)
        assertTrue(repo.captions.value.single().isFinal)
        assertEquals("hello 0", repo.captions.value.single().translatedText)
        assertEquals(1, engine.maxActive)
        assertEquals(1, engine.released)
        pipeline.stop()
        assertEquals(SessionState.Idle, repo.sessionState.value)
    }

    @Test
    fun slowInferenceDoesNotStopCaptureOrCreateParallelJobs() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 500 }
        var captured = 0
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(10) { emit(segment(session, "$it")); captured++; delay(20) }
        } })
        pipeline.start()
        advanceTimeBy(250)
        assertEquals(10, captured)
        assertTrue(repo.captions.value.isEmpty())
        advanceUntilIdle()
        assertEquals(10, repo.captions.value.size)
        assertEquals(1, engine.maxActive)
    }

    @Test
    fun newerRevisionRejectsLateTranslation() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { translationDelay = 1_000 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, revision = 0, final = false))
            delay(600)
            emit(segment(session, revision = 1))
        } })
        pipeline.start()
        advanceTimeBy(1_500)
        val caption = repo.captions.value.single()
        assertEquals(1, caption.revision)
        assertNotEquals("hello 0", caption.translatedText)
        advanceUntilIdle()
        assertEquals("hello 1", repo.captions.value.single().translatedText)
    }

    @Test
    fun pauseFlushesAndResumeCreatesFreshQueues() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        var stop = false
        var captures = 0
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            stop = false
            captures++
            while (!stop) delay(20)
            emit(segment(session))
        } }, { stop = true })
        pipeline.start()
        runCurrent()
        pipeline.pause()
        assertEquals(SessionState.Paused, repo.sessionState.value)
        assertTrue(repo.captions.value.single().isFinal)
        pipeline.resume()
        runCurrent()
        pipeline.stop()
        assertEquals(2, captures)
        assertEquals(2, repo.captions.value.size)
        assertEquals(2, engine.released)
    }

    @Test
    fun overloadFailsExplicitlyAndReleasesResources() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 10_000 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY + 2) { emit(segment(session, "$it")) }
        } })
        pipeline.start()
        advanceUntilIdle()
        assertTrue(repo.sessionState.value is SessionState.FatalError)
        assertEquals(1, engine.released)
        assertEquals(0f, repo.audioLevel.value)
    }

    @Test
    fun stopWhilePreparingCancelsWithoutStartingCapture() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { preparationDelay = 60_000 }
        var captured = false
        val pipeline = pipeline(this, repo, engine, { flow { captured = true } })
        pipeline.start()
        runCurrent()
        pipeline.stop()
        assertFalse(captured)
        assertEquals(1, engine.released)
        assertEquals(SessionState.Idle, repo.sessionState.value)
    }

    @Test
    fun manyPartialSnapshotsCannotCrowdOutFinal() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 1_000 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(100) { emit(segment(session, revision = it, final = false)) }
            emit(segment(session, revision = 100))
        } })
        pipeline.start()
        advanceUntilIdle()
        assertTrue(repo.captions.value.single().isFinal)
        assertEquals(100, repo.captions.value.single().revision)
        assertEquals("hello 100", repo.captions.value.single().translatedText)
        assertFalse(repo.sessionState.value is SessionState.FatalError)
    }

    @Test
    fun captureFailureCancelsWorkersAndCleansUp() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        val pipeline = pipeline(this, repo, engine, { flow { error("Microphone disconnected") } })
        pipeline.start()
        advanceUntilIdle()
        assertTrue(repo.sessionState.value is SessionState.FatalError)
        assertEquals(1, engine.released)
    }
}
