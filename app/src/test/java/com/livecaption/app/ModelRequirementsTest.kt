package com.livecaption.app

import com.livecaption.app.data.models.ModelManager.ModelSpec
import com.livecaption.app.domain.model.Language
import com.livecaption.app.ui.models.ModelUiState
import org.junit.Assert.*
import org.junit.Test

class ModelRequirementsTest {
    private fun model(id: String, type: String, required: Boolean = true) = ModelSpec(
        id, type, id, "MIT", null, null, null, emptyList(), required
    )

    @Test
    fun optionalModelsDoNotBlockContinueToCaptions() {
        val state = ModelUiState(
            listOf(
                model("silero-vad", "vad"),
                model("whisper-tiny-multilingual-int8", "asr"),
                model("bergamot-nl-en", "translation", false)
            ),
            setOf("silero-vad", "whisper-tiny-multilingual-int8")
        )
        assertTrue(state.allInstalled)
    }

    @Test
    fun sourceLanguageRequiresItsOwnTranslationModel() {
        val models = listOf(
            model("silero-vad", "vad"),
            model("whisper-tiny-multilingual-int8", "asr"),
            model("bergamot-nl-en", "translation"),
            model("bergamot-tr-en", "translation")
        )
        for (language in listOf(Language.DUTCH, Language.TURKISH, Language.ENGLISH)) {
            val needed = models.filter { it.isNeededFor(language) }
            val expected = mutableListOf("silero-vad", "whisper-tiny-multilingual-int8")
            if (language != Language.ENGLISH) expected += "bergamot-${language.bcp47Tag}-en"
            assertEquals(expected, needed.map { it.id })
            assertEquals(language == Language.ENGLISH,
                ModelUiState(needed, setOf("silero-vad", "whisper-tiny-multilingual-int8")).allInstalled)
        }
    }

    @Test
    fun anyCompatibleInstalledSpeechModelSatisfiesSetup() {
        val models = listOf(
            model("silero-vad", "vad"),
            model("whisper-tiny", "asr"),
            model("whisper-base", "asr", false),
            model("bergamot-nl-en", "translation")
        )
        val base = setOf("silero-vad", "whisper-base", "bergamot-nl-en")
        assertTrue(ModelUiState(models, base).allInstalled)
        assertTrue(ModelUiState(models, base).missingRequired.isEmpty())
        assertFalse(ModelUiState(models, base - "bergamot-nl-en").allInstalled)
        val noSpeech = ModelUiState(models, base - "whisper-base")
        assertFalse(noSpeech.allInstalled)
        assertEquals(listOf("whisper-tiny"), noSpeech.missingRequired.map { it.id })
    }

    @Test
    fun highMemoryOnlySpeechModelDoesNotSatisfyLowRamSetup() {
        val models = listOf(
            model("silero-vad", "vad"), model("whisper-tiny", "asr"),
            model("whisper-small", "asr", false).copy(requiresHighMemory = true)
        )
        val installed = setOf("silero-vad", "whisper-small")
        assertTrue(ModelUiState(models, installed).allInstalled)
        assertFalse(ModelUiState(models, installed, isLowRam = true).allInstalled)
    }
}
