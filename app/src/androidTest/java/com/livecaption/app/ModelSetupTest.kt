package com.livecaption.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.domain.model.Language
import com.livecaption.app.ui.models.ModelScreen
import com.livecaption.app.ui.models.ModelUiState
import com.livecaption.app.ui.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ModelSetupTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun manifestShipsWhisperAccuracyUpgrades() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = ModelManager(context)
        val asrModels = manager.loadManifest().filter { it.type == "asr" }
        assertEquals(
            listOf(
                "whisper-tiny-multilingual-int8",
                "whisper-small-multilingual-int8",
                "whisper-base-multilingual-int8"
            ),
            asrModels.map { it.id }
        )
        assertEquals(
            listOf("silero-vad", "whisper-tiny-multilingual-int8", "whisper-small-multilingual-int8",
                "whisper-base-multilingual-int8", "bergamot-nl-en"),
            manager.modelsNeededFor(Language.DUTCH).map { it.id }
        )
    }

    @Test
    fun higherAccuracyWhisperIsAvailableAsAnOptionalDownload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val small = ModelManager(context).loadManifest()
            .find { it.id == "whisper-small-multilingual-int8" }
        assertNotNull("Whisper Small is missing from Offline models", small)
        assertFalse(requireNotNull(small).isNeededFor(Language.DUTCH))
    }

    @Test
    fun usesSmallForAccuracyAndTinyWhenAccuracyPreferenceIsOff() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("precisionModels") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = ModelManager(context)
        assertEquals("whisper-small-multilingual-int8", manager.resolveAsrModel(preferQuality = true).id)
        assertEquals("whisper-base-multilingual-int8", manager.resolveAsrModel(preferQuality = true, isLowRam = true).id)
        assertEquals("whisper-tiny-multilingual-int8", manager.resolveAsrModel(preferQuality = false).id)
    }

    @Test
    fun dutchSetupRequiresBergamotAlongsideSpeechModels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = ModelManager(context).loadManifest()
        composeRule.setContent {
            Theme {
                ModelScreen(
                    state = ModelUiState(
                        models = models.filter { it.isNeededFor(Language.DUTCH) },
                        installed = setOf("silero-vad", "whisper-tiny-multilingual-int8")
                    ),
                    sessionActive = false,
                    onDownload = {}, onDelete = {}, onCancel = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Continue to captions").assertDoesNotExist()
        composeRule.onNodeWithText("Bergamot", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Download required models").assertIsDisplayed()
    }

    @Test
    fun dutchSetupAcceptsBaseWithoutTiny() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = ModelManager(context).modelsNeededFor(Language.DUTCH)
        composeRule.setContent {
            Theme {
                ModelScreen(
                    state = ModelUiState(models = models, installed = setOf(
                        "silero-vad", "whisper-base-multilingual-int8", "bergamot-nl-en"
                    )),
                    sessionActive = false,
                    onDownload = {}, onDelete = {}, onCancel = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Continue to captions").assertIsDisplayed()
        composeRule.onNodeWithText("Download required models").assertDoesNotExist()
    }
}
