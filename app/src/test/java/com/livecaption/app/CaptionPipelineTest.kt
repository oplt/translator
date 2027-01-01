package com.livecaption.app

import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.di.AppContainer
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.engine.SpeechRecognizer
import com.livecaption.app.domain.engine.TextTranslationEngine
import com.livecaption.app.domain.model.*
import com.livecaption.app.metrics.SessionMetrics
import com.livecaption.app.service.CaptionPipeline
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CaptionPipelineTest {
    private class Engine : SpeechRecognizer, TextTranslationEngine {
        var released = 0
        var active = 0
        var maxActive = 0
        var preparationDelay = 0L
        var recognitionDelay = 0L
        var translationDelay = 0L
        val nativeCalls = mutableListOf<String>()
        val translationInputs = mutableListOf<String>()
        override suspend fun prepare(language: Language) { delay(preparationDelay) }
        override suspend fun recognize(segment: SpeechSegment): RecognitionResult {
            nativeCalls += "source:${segment.segmentId}:${segment.revision}"
            active++
            maxActive = maxOf(maxActive, active)
            try {
                delay(recognitionDelay)
                return RecognitionResult(segment.sessionId, segment.segmentId, segment.revision,
                    "hallo ${segment.revision}", segment.startTimestampMs, segment.endTimestampMs, Language.DUTCH, segment.isFinal)
            } finally { active-- }
        }
        override suspend fun translate(text: String): String {
            translationInputs += text
            nativeCalls += "translation:$text"
            delay(translationDelay)
            return text.replace("hallo", "hello")
        }
        override fun supportedLanguages() = Language.ALL
        override suspend fun release() { released++ }
    }
    private fun segment(session: String, id: String = "a", revision: Int = 0, final: Boolean = true) =
        SpeechSegment(session, id, revision, ShortArray(512), 0, 32, final)

    private fun pipeline(scope: CoroutineScope, repo: InMemoryCaptionRepository, engine: Engine,
        source: (String) -> Flow<SpeechSegment>, stop: () -> Unit = {}) = CaptionPipeline(
        source, stop, engine, CaptionStabilizer(), TextTranslationEngine(engine::translate), repo, { UserSettings.DEFAULT.copy(translatePartials = true) }, scope)

    @Test
    fun preparesTranslationDuringCaptureWithoutDelayingOriginalCaption() = runTest {
        val repo = InMemoryCaptionRepository()
        val recognizer = Engine()
        val warmingUp = CompletableDeferred<Unit>()
        val translator = object : TextTranslationEngine {
            override suspend fun prepare() {
                warmingUp.complete(Unit)
                delay(500)
            }

            override suspend fun translate(text: String) = text.replace("hallo", "hello")
        }
        val pipeline = CaptionPipeline(
            segmentSource = { session -> flow {
                warmingUp.await()
                emit(segment(session))
            } },
            stopCapture = {},
            recognizer = recognizer,
            stabilizer = CaptionStabilizer(),
            translator = translator,
            captionRepository = repo,
            settingsProvider = { UserSettings.DEFAULT },
            scope = this
        )
        pipeline.start()
        advanceTimeBy(1)

        assertEquals("hallo 0", repo.captions.value.single().originalText)
        assertNull(repo.captions.value.single().translatedText)
        advanceUntilIdle()
        assertEquals("hello 0", repo.captions.value.single().translatedText)
    }

    @Test
    fun completedPartialIsVisibleWhileQueuedFinalIsStillDecoding() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 1_000 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, revision = 0, final = false))
            delay(100)
            emit(segment(session, revision = 1))
        } })
        pipeline.start()
        advanceTimeBy(1_001)

        assertEquals("hallo 0", repo.captions.value.single().originalText)
        assertFalse(repo.captions.value.single().isFinal)
        assertTrue(engine.nativeCalls.none { it.startsWith("translation:") })
        advanceUntilIdle()
        assertTrue(repo.captions.value.single().isFinal)
        assertEquals("hello 1", repo.captions.value.single().translatedText)
    }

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
        assertEquals(listOf(repo.captions.value.single().originalText), engine.translationInputs)
        assertEquals(1, engine.maxActive)
        assertEquals(1, engine.released)
        pipeline.stop()
        assertTrue(repo.sessionState.value is SessionState.Idle ||
            repo.sessionState.value is SessionState.FatalError)
    }

    @Test
    fun measuresFirstCaptionFinalAndTranslationWithMonotonicTime() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply {
            preparationDelay = 5
            recognitionDelay = 20
            translationDelay = 30
        }
        val summaries = mutableListOf<String>()
        fun clock() = (testScheduler.currentTime + 1) * 1_000_000L
        val metrics = SessionMetrics({ true }, { summaries.add(it) }, ::clock)
        val pipeline = CaptionPipeline(
            segmentSource = { session ->
                flow {
                    val onset = clock()
                    delay(100)
                    emit(segment(session).copy(speechStartedNanos = onset, endpointNanos = clock()))
                }
            },
            stopCapture = {},
            recognizer = engine,
            stabilizer = CaptionStabilizer(),
            translator = TextTranslationEngine(engine::translate),
            captionRepository = repo,
            settingsProvider = { UserSettings.DEFAULT },
            scope = this,
            metrics = metrics
        )
        pipeline.start()
        advanceUntilIdle()

        fun p50(name: String) = summaries.single { "metric=$name " in it }
            .substringAfter("p50=").substringBefore(' ').toLong()
        assertEquals(5L, p50("asr_model_load_ms"))
        assertEquals(120L, p50("speech_start_to_first_caption_ms"))
        assertEquals(20L, p50("endpoint_to_final_caption_ms"))
        assertEquals(30L, p50("final_caption_to_translation_ms"))
        assertEquals(50L, p50("endpoint_to_translation_ms"))
        assertTrue(summaries.any { "metric=session_phone_input total=1" in it })
        assertEquals("hello 0", repo.captions.value.single().translatedText)
        assertTrue(summaries.last().endsWith("complete=1"))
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
        assertEquals(10, repo.captions.value.count { it.translationStatus == TranslationStatus.COMPLETED })
        assertEquals(1, engine.maxActive)
    }

    @Test
    fun stopDrainsMoreThanFifteenSecondsOfQueuedFinals() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 1_000 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(20) { emit(segment(session, "$it")) }
        } })
        pipeline.start()
        runCurrent()
        pipeline.stop()
        assertEquals(20, repo.captions.value.count { it.isFinal })
        assertEquals(SessionState.Idle, repo.sessionState.value)
    }

    @Test
    fun temporaryBacklogPreservesFinalPhrasesAndSkipsOptionalPartials() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 500 }
        var captured = 0
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(40) { index ->
                emit(segment(session, "final$index"))
                emit(segment(session, "preview$index", final = false))
                captured++
                delay(100)
            }
        } })
        pipeline.start()
        advanceTimeBy(4_001)
        assertEquals(40, captured)
        advanceUntilIdle()
        assertEquals((0 until 40).map { "final$it" }, repo.captions.value.map { it.segmentId })
        assertTrue(engine.nativeCalls.none { it.startsWith("source:preview") })
        assertTrue(repo.sessionState.value !is SessionState.FatalError)
    }

    @Test
    fun finalTranslationBypassesAnOptionalPartialDebounce() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, revision = 0, final = false))
            delay(100)
            emit(segment(session, revision = 1))
        } })

        pipeline.start()
        advanceTimeBy(101)

        assertEquals(listOf("source:a:0", "source:a:1", "translation:hallo 1"), engine.nativeCalls)
        assertEquals("hello 1", repo.captions.value.single().translatedText)
    }

    @Test
    fun onlyLatestPartialPassesDebounce() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, revision = 0, final = false))
            delay(100)
            emit(segment(session, revision = 1, final = false))
            delay(500)
            emit(segment(session, revision = 2))
        } })

        pipeline.start()
        advanceUntilIdle()

        assertEquals(listOf("translation:hallo 1", "translation:hallo 2"),
            engine.nativeCalls.filter { it.startsWith("translation:") })
    }

    @Test
    fun slowTextTranslationDoesNotBlockLaterCaptions() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 100; translationDelay = 500 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, "a"))
            delay(50)
            emit(segment(session, "b"))
        } })

        pipeline.start()
        advanceTimeBy(201)

        assertEquals(listOf("source:a:0", "source:b:0", "translation:hallo 0"), engine.nativeCalls)
        assertEquals(2, repo.captions.value.count { it.isFinal })
        assertTrue(repo.captions.value.none { it.translationStatus == TranslationStatus.COMPLETED })
        advanceUntilIdle()
        assertTrue(repo.captions.value.all { it.translationStatus == TranslationStatus.COMPLETED })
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
    fun pauseDoesNotCleanupSourceButStopDoes() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        var cleanupCalls = 0
        var stopped = false
        val pipeline = CaptionPipeline(
            segmentSource = { session -> flow {
                stopped = false
                while (!stopped) delay(20)
                emit(segment(session))
            } },
            stopCapture = { stopped = true },
            recognizer = engine,
            stabilizer = CaptionStabilizer(),
            translator = TextTranslationEngine(engine::translate),
            captionRepository = repo,
            settingsProvider = { UserSettings.DEFAULT },
            scope = this,
            cleanupCapture = { cleanupCalls++ }
        )

        pipeline.start()
        runCurrent()
        pipeline.pause()
        assertEquals(0, cleanupCalls)
        pipeline.resume()
        runCurrent()
        pipeline.stop()

        assertEquals(1, cleanupCalls)
    }

    @Test
    fun stopDoesNotWaitForeverForABlockingSource() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        val pipeline = CaptionPipeline(
            segmentSource = { session -> flow {
                while (true) delay(20)
            } },
            stopCapture = { kotlinx.coroutines.awaitCancellation() },
            recognizer = engine,
            stabilizer = CaptionStabilizer(),
            translator = TextTranslationEngine(engine::translate),
            captionRepository = repo,
            settingsProvider = { UserSettings.DEFAULT },
            scope = this
        )

        pipeline.start()
        runCurrent()
        pipeline.stop()

        assertTrue(repo.sessionState.value is SessionState.Idle ||
            repo.sessionState.value is SessionState.FatalError)
    }

    @Test
    fun sourceFailureFlushesActiveSpeechAndRunsCleanup() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        var cleanupCalls = 0
        val pipeline = CaptionPipeline(
            segmentSource = { session -> flow {
                emit(segment(session, "flush", final = false))
                delay(20)
                throw IllegalStateException("capture stopped")
            } },
            stopCapture = {},
            recognizer = engine,
            stabilizer = CaptionStabilizer(),
            translator = TextTranslationEngine(engine::translate),
            captionRepository = repo,
            settingsProvider = { UserSettings.DEFAULT },
            scope = this,
            cleanupCapture = { cleanupCalls++ }
        )

        pipeline.start()
        advanceUntilIdle()

        assertEquals(1, cleanupCalls)
        assertTrue(repo.sessionState.value is SessionState.FatalError)
        assertEquals("flush", repo.captions.value.singleOrNull()?.segmentId)
    }

    @Test
    fun externalGlassesFailureDrainsFinalSpeechBeforeShutdown() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        var stopped = false
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, "active", final = false))
            while (!stopped) delay(20)
            emit(segment(session, "active", revision = 1))
        } }, { stopped = true })
        pipeline.start()
        runCurrent()
        val failure = SessionState.FatalError(
            AppError.ResourceFailure("smart glasses", "Glasses disconnected during capture")
        )
        repo.setSessionState(failure)

        pipeline.stop()

        assertEquals(failure, repo.sessionState.value)
        assertTrue(repo.captions.value.single().isFinal)
        assertEquals("active", repo.captions.value.single().segmentId)
    }

    @Test
    fun processingDelayAppearsOnlyAfterSlowRecognitionAndClearsWhenDrained() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 2_500 }
        var stopped = false
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session))
            while (!stopped) delay(20)
        } }, { stopped = true })
        pipeline.start()
        runCurrent()
        assertFalse(AppContainer.processingDelayed.value)

        advanceTimeBy(1_999)
        runCurrent()
        assertFalse(AppContainer.processingDelayed.value)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(AppContainer.processingDelayed.value)
        advanceTimeBy(500)
        runCurrent()
        assertFalse(AppContainer.processingDelayed.value)

        pipeline.stop()
    }

    @Test
    fun overloadFailsExplicitlyAndReleasesResources() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 10_000 }
        var stopRequests = 0
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY + 2) { emit(segment(session, "$it")) }
        } }, { stopRequests++ })
        pipeline.start()
        runCurrent()
        assertEquals(SessionState.Stopping, repo.sessionState.value)
        assertEquals(1, stopRequests)
        advanceUntilIdle()
        assertTrue(repo.sessionState.value is SessionState.FatalError)
        assertEquals((0 until AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY).map { it.toString() },
            repo.captions.value.map { it.segmentId })
        assertEquals(1, engine.released)
        assertEquals(0f, repo.audioLevel.value)
        val failure = repo.sessionState.value
        pipeline.stop()
        assertEquals(failure, repo.sessionState.value)
    }

    @Test
    fun overloadStopsCaptureEarlyEnoughToDrainBufferedFinals() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 100 }
        val highWaterMark = AppConfig.RECOGNITION_RESULT_QUEUE_CAPACITY - AppConfig.RECOGNITION_DRAIN_RESERVE_ITEMS
        var stopRequested = false
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(highWaterMark) { emit(segment(session, "$it")) }
            assertTrue(stopRequested)
            emit(segment(session, "flush"))
        } }, { stopRequested = true })
        pipeline.start()
        advanceUntilIdle()

        val failure = repo.sessionState.value as SessionState.FatalError
        assertTrue(failure.error.toString().contains("Start again"))
        assertEquals((0 until highWaterMark).map { it.toString() } + "flush",
            repo.captions.value.map { it.segmentId })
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

    @Test
    fun captureFailureDrainsAlreadyQueuedFinalsBeforeReportingError() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { recognitionDelay = 100 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            repeat(5) { emit(segment(session, "$it")) }
            error("Audio capture stalled")
        } })
        pipeline.start()
        advanceUntilIdle()
        assertEquals((0 until 5).map { "$it" }, repo.captions.value.map { it.segmentId })
        assertTrue(repo.captions.value.all { it.translationStatus == TranslationStatus.COMPLETED })
        val error = repo.sessionState.value as SessionState.FatalError
        assertTrue(error.error.toString().contains("Audio capture stalled"))
    }

    @Test
    fun stopMarksTranslationsThatExceedDrainTimeoutAsFailed() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine().apply { translationDelay = AppConfig.SESSION_DRAIN_TIMEOUT_MS * 2 }
        val pipeline = pipeline(this, repo, engine, { session -> flow {
            emit(segment(session, "a"))
            emit(segment(session, "b"))
        } })
        pipeline.start()
        runCurrent()
        assertEquals(2, repo.captions.value.count { it.translationStatus == TranslationStatus.PENDING })

        pipeline.stop()

        val error = repo.sessionState.value as SessionState.FatalError
        assertTrue(error.error.toString().contains("timed out"))
        assertEquals(2, repo.captions.value.count { it.translationStatus == TranslationStatus.FAILED })
        assertEquals(1, engine.released)
    }

    @Test
    fun duplicateOnlyFinalRetractsItsEarlierPartialCaption() = runTest {
        val repo = InMemoryCaptionRepository()
        val recognizer = object : SpeechRecognizer {
            override suspend fun prepare(language: Language) {}
            override suspend fun recognize(segment: SpeechSegment) = RecognitionResult(
                segment.sessionId, segment.segmentId, segment.revision,
                if (segment.segmentId == "a") "the train leaves at nine"
                else if (segment.isFinal) "at nine." else "at nine tomorrow",
                segment.startTimestampMs, segment.endTimestampMs, Language.ENGLISH, segment.isFinal
            )
            override fun supportedLanguages() = Language.ALL
            override suspend fun release() {}
        }
        val pipeline = CaptionPipeline(
            { session -> flow {
                emit(segment(session, "a").copy(endTimestampMs = 5000))
                delay(1)
                emit(segment(session, "b", final = false).copy(startTimestampMs = 4680, endTimestampMs = 6000))
                delay(1)
                assertEquals(2, repo.captions.value.size)
                emit(segment(session, "b", revision = 1).copy(startTimestampMs = 4680, endTimestampMs = 6100))
            } }, {}, recognizer, CaptionStabilizer(), TextTranslationEngine { error("English needs no translation") },
            repo, { UserSettings.DEFAULT.copy(sourceLanguage = Language.ENGLISH) }, this
        )
        pipeline.start()
        advanceUntilIdle()

        assertEquals(listOf("the train leaves at nine"), repo.captions.value.map { it.originalText })
        assertTrue(repo.captions.value.single().isFinal)
    }

    @Test
    fun translationCleanupFailureStillResetsAudioAndFinishesMetrics() = runTest {
        val repo = InMemoryCaptionRepository()
        val engine = Engine()
        val uncaught = mutableListOf<Throwable>()
        val cleanupScope = CoroutineScope(backgroundScope.coroutineContext +
            CoroutineExceptionHandler { _, error -> uncaught += error })
        val summaries = mutableListOf<String>()
        val translator = object : TextTranslationEngine {
            override suspend fun translate(text: String) = "hello"
            override suspend fun release() { error("Renderer cleanup failed") }
        }
        val pipeline = CaptionPipeline(
            { session -> flow {
                repo.setAudioLevel(0.8f)
                emit(segment(session))
            } }, {}, engine, CaptionStabilizer(), translator, repo,
            { UserSettings.DEFAULT }, cleanupScope,
            metrics = SessionMetrics({ true }, summaries::add)
        )
        pipeline.start()
        runCurrent()

        assertTrue("Cleanup failures must be reported in session state", repo.sessionState.value is SessionState.FatalError)
        assertTrue("Cleanup failure escaped the session", uncaught.isEmpty())
        assertEquals(0f, repo.audioLevel.value)
        assertEquals(1, engine.released)
        assertTrue(summaries.last().endsWith("complete=1"))
    }
}
