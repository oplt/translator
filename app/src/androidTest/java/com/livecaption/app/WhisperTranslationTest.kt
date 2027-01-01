package com.livecaption.app

import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.repository.InMemoryCaptionRepository
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.data.speech.SherpaRecognizer
import com.livecaption.app.data.speech.WhisperSpeechTranslator
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.livecaption.app.domain.model.*
import com.livecaption.app.service.CaptionPipeline
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WhisperTranslationTest {
    @Test
    fun independentModelsTranscribeAndTranslateConcurrently() = runBlocking {
        val (transcriber, segment) = fixture()
        val (translationModel, _) = fixture()
        val translator = WhisperSpeechTranslator(translationModel, Language.DUTCH)
        try {
            transcriber.prepare(Language.DUTCH)
            translator.prepare()
            repeat(3) {
                coroutineScope {
                    val dutch = async { transcriber.recognize(segment).text }
                    val english = async { translator.translate("", segment) }
                    assertTrue(dutch.await().lowercase().startsWith("de "))
                    assertTrue(english.await().lowercase().startsWith("the train"))
                }
            }
        } finally {
            transcriber.release()
            translator.release()
        }
    }
    private fun fixture(): Pair<SherpaRecognizer, SpeechSegment> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("whisperTranslation") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tier = InstrumentationRegistry.getArguments().getString("whisperTier") ?: "tiny"
        require(tier in setOf("tiny", "base", "small"))
        val directory = File(context.filesDir, "models/whisper-$tier-multilingual-int8")
        val engine = SherpaRecognizer(
            File(directory, "$tier-encoder.int8.onnx").path,
            File(directory, "$tier-decoder.int8.onnx").path,
            File(directory, "$tier-tokens.txt").path,
            tailPaddingFrames = InstrumentationRegistry.getArguments().getString("tailFrames")?.toInt() ?: 500
        )
        val bytes = File(context.cacheDir, "dutch_translation.pcm").readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = ShortArray(buffer.remaining()).also { buffer.get(it) }
        return engine to SpeechSegment("session", "phrase", 0, samples, 0, samples.size * 1000L / 16000, true)
    }

    @Test
    fun replayDutchPrecisionProbe() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("precisionProbe") == "true")
        val (engine, segment) = fixture()
        try {
            engine.prepare(Language.DUTCH)
            val result = engine.recognize(segment)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            File(context.cacheDir, "dutch-precision.txt").writeText(result.text)
            assertTrue("No text recognized from voiced fixture", result.text.isNotBlank())
        } finally { engine.release() }
    }

    @Test
    fun reportsMeaningOfDutchTrainFixture() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("whisperQuality") == "true")
        val (engine, segment) = fixture()
        try {
            engine.prepare(Language.DUTCH)
            val dutch = engine.recognize(segment).text
            val english = engine.translate(dutch, segment)
            val report = org.json.JSONObject().put("dutch", dutch).put("english", english)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            File(context.cacheDir, "translation-quality.json").writeText(report.toString())
            assertTrue("Expected a train translation: $english", english.lowercase().contains("train"))
            assertTrue("Half tien means 9:30, not 10:30: $english",
                Regex("(?i)(half past nine|nine.thirty|9[:.]30)").containsMatchIn(english))
        } finally { engine.release() }
    }

    @Test
    fun pipelinePublishesDutchAndEnglishUsingOnlyWhisper() = runBlocking {
        val (engine, segment) = fixture()
        val repository = InMemoryCaptionRepository()
        val pipeline = CaptionPipeline(
            { session -> flowOf(segment.copy(sessionId = session)) }, {}, engine,
            CaptionStabilizer(), engine, repository, { UserSettings.DEFAULT }, this
        )
        try {
            pipeline.start()
            val caption = withTimeout(20_000) {
                repository.captions.first { it.singleOrNull()?.translationStatus == TranslationStatus.COMPLETED }.single()
            }
            val dutch = caption.originalText.lowercase()
            assertTrue("Dutch fixture output: $dutch", dutch.startsWith("de ") && dutch.contains(" om "))
            assertTrue("English fixture output: ${caption.translatedText}", caption.translatedText!!.lowercase().startsWith("the train"))
            assertEquals(Language.DUTCH, caption.sourceLanguage)
            assertEquals(Language.ENGLISH, caption.targetLanguage)
        } finally { pipeline.stop() }
    }

    @Test
    fun translationDoesNotChangeTheNextDutchTranscription() = runBlocking {
        val (engine, segment) = fixture()
        try {
            engine.prepare(Language.DUTCH)
            val dutch = engine.recognize(segment).text
            val english = engine.translate(dutch, segment)
            assertTrue("English fixture output: $english", english.lowercase().startsWith("the train"))
            assertEquals(dutch, engine.recognize(segment.copy(revision = 1)).text)
        } finally { engine.release() }
    }
}
