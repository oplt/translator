package com.livecaption.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livecaption.app.ui.components.CaptionList
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.domain.glasses.GlassesLifecycleState
import com.livecaption.app.ui.caption.CaptionScreen
import com.livecaption.app.ui.caption.CaptionUiState
import com.livecaption.app.ui.components.CaptionItem
import com.livecaption.app.ui.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose instrumentation tests for CaptionScreen.
 */
class CaptionScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun growingCaptionKeepsItsNewestWordsVisible() {
        val caption = mutableStateOf(sampleCaption(original = "first", translated = null, isFinal = false))
        composeRule.setContent {
            Theme { CaptionList(listOf(caption.value), 20, true, Modifier.height(200.dp)) }
        }
        composeRule.runOnIdle {
            caption.value = caption.value.copy(
                revision = 2,
                originalText = (1..60).joinToString("\n") { "line $it" }
            )
        }
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithText(caption.value.originalText).fetchSemanticsNode()
        // The text's last line must be within the 200dp caption viewport.
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(caption.value.originalText)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val lastLineBottom = node.positionInRoot.y + layouts.single().getLineBottom(59)
        assertTrue("Newest words are below the viewport: $lastLineBottom",
            lastLineBottom <= composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom)
    }

    private fun sampleCaption(
        segmentId: String = "seg1",
        original: String = "hallo",
        translated: String? = "hello",
        sourceLanguage: Language = Language.DUTCH,
        targetLanguage: Language = Language.ENGLISH,
        isFinal: Boolean = true,
        status: TranslationStatus = TranslationStatus.COMPLETED
    ) = Caption(
        sessionId = "s1", segmentId = segmentId, revision = 1,
        createdAtMs = 0, updatedAtMs = 0,
        originalText = original, translatedText = translated,
        sourceLanguage = sourceLanguage, targetLanguage = targetLanguage,
        isFinal = isFinal, translationStatus = status
    )

    @Test
    fun originalStaysAboveItalicTranslationWithoutMovingWhenItArrives() {
        val caption = mutableStateOf(sampleCaption(translated = null, status = TranslationStatus.PENDING))
        composeRule.setContent {
            Theme { CaptionItem(caption.value, fontSizeSp = 20, showOriginal = true) }
        }
        val originalTop = composeRule.onNodeWithText("hallo").fetchSemanticsNode().boundsInRoot.top
        composeRule.runOnIdle {
            caption.value = caption.value.copy(translatedText = "hello", translationStatus = TranslationStatus.COMPLETED)
        }
        val original = composeRule.onNodeWithText("hallo").fetchSemanticsNode().boundsInRoot
        val translation = composeRule.onNodeWithText("hello").fetchSemanticsNode().boundsInRoot
        assertEquals(originalTop, original.top, 0.1f)
        assertTrue(translation.top >= original.bottom)
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("hello").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        assertEquals(FontStyle.Italic, layouts.single().layoutInput.style.fontStyle)
    }

    @Test
    fun bilingualCaptionRendersBothLanguages() {
        val state = CaptionUiState(
            captions = listOf(sampleCaption()),
            sessionState = SessionState.Listening,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("hallo").assertIsDisplayed()
        composeRule.onNodeWithText("hello").assertIsDisplayed()
    }

    @Test
    fun originalRemainsVisibleUntilTranslationHasText() {
        val caption = mutableStateOf(sampleCaption(translated = null, status = TranslationStatus.NOT_REQUESTED))
        composeRule.setContent {
            Theme { CaptionItem(caption.value, fontSizeSp = 16, showOriginal = false) }
        }

        composeRule.onNodeWithText("hallo").assertIsDisplayed()
        for (status in listOf(TranslationStatus.PENDING, TranslationStatus.FAILED, TranslationStatus.COMPLETED)) {
            composeRule.runOnIdle { caption.value = caption.value.copy(translationStatus = status, translatedText = "") }
            composeRule.onNodeWithText("hallo").assertIsDisplayed()
        }

        composeRule.runOnIdle { caption.value = caption.value.copy(translatedText = "hello") }
        composeRule.onNodeWithText("hello").assertIsDisplayed()
        composeRule.onNodeWithText("hallo").assertDoesNotExist()
    }

    @Test
    fun startButtonInvokesCallbackWhenIdle() {
        var started = false
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = { started = true }, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithContentDescription("Start recording").performClick()
        assertTrue(started)
    }

    @Test
    fun selectedDisconnectedGlassesAreShownWhileIdle() {
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = true,
            inputSource = GlassesInputSource.GLASSES,
            glassesConnection = GlassesLifecycleState.Disconnected
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Glasses disconnected").assertIsDisplayed()
    }

    @Test
    fun stopButtonInvokesCallbackWhenListening() {
        var stopped = false
        val state = CaptionUiState(
            sessionState = SessionState.Listening,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = { stopped = true },
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithContentDescription("Stop recording").performClick()
        assertTrue(stopped)
    }

    @Test
    fun permissionErrorIsDisplayed() {
        val state = CaptionUiState(
            sessionState = SessionState.FatalError(AppError.MicrophonePermissionDenied),
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Microphone permission", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun modelsNotReadyStateDisplaysSetupAction() {
        var openedModels = false
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = false
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = { openedModels = true },
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Welcome to LiveCaption").assertIsDisplayed()
        composeRule.onAllNodesWithText("Set up offline models")[0].performClick()
        assertTrue(openedModels)
    }

    @Test
    fun languageSelectorDisplaysCurrentPair() {
        val state = CaptionUiState(
            sourceLanguage = Language.DUTCH,
            targetLanguage = Language.ENGLISH,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Dutch").assertIsDisplayed()
        composeRule.onNodeWithText("English").assertIsDisplayed()
    }

    @Test
    fun englishSpeechShowsEnglishCaptionsWithoutDuplicate() {
        val state = CaptionUiState(
            captions = listOf(
                sampleCaption(
                    original = "Good morning",
                    translated = "Good morning",
                    sourceLanguage = Language.ENGLISH,
                    targetLanguage = Language.ENGLISH
                )
            ),
            sourceLanguage = Language.ENGLISH,
            targetLanguage = Language.ENGLISH,
            sessionState = SessionState.Listening,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("English captions").assertIsDisplayed()
        composeRule.onAllNodesWithText("Good morning").assertCountEquals(1)
    }

    @Test
    fun translationFailurePreservesSourceText() {
        val state = CaptionUiState(
            captions = listOf(
                sampleCaption(
                    original = "Waar is het station?",
                    translated = null,
                    status = TranslationStatus.FAILED
                )
            ),
            sessionState = SessionState.Listening,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("Waar is het station?").assertIsDisplayed()
        composeRule.onNodeWithText("Translation unavailable").assertIsDisplayed()
    }

    @Test
    fun clearCaptionsAsksForConfirmation() {
        var cleared = false
        val state = CaptionUiState(
            captions = listOf(sampleCaption()),
            sessionState = SessionState.Idle,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = { cleared = true }, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithContentDescription("Clear captions and translation").performClick()
        assertFalse(cleared)
        composeRule.onNodeWithText("Clear captions?").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performClick()
        assertTrue(cleared)
    }

    @Test
    fun fontSizeIndicatorUpdatesWhenSizeControlsAreClicked() {
        val state = mutableStateOf(
            CaptionUiState(
                sessionState = SessionState.Idle,
                modelsReady = true,
                settings = UserSettings.DEFAULT.copy(fontSizeSp = 20)
            )
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state.value,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> },
                    onChangeFontSize = { delta ->
                        state.value = state.value.copy(
                            settings = state.value.settings.copy(
                                fontSizeSp = state.value.settings.fontSizeSp + delta
                            )
                        )
                    }
                )
            }
        }
        composeRule.onNodeWithText("20sp").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Increase caption size").performClick()
        composeRule.onNodeWithText("22sp").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Decrease caption size").performClick()
        composeRule.onNodeWithText("20sp").assertIsDisplayed()
    }

    @Test
    fun quickFontSizeControlsInvokeCallback() {
        var lastDelta = 0
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> },
                    onChangeFontSize = { lastDelta = it }
                )
            }
        }
        composeRule.onNodeWithContentDescription("Increase caption size").performClick()
        assertEquals(2, lastDelta)
        composeRule.onNodeWithContentDescription("Decrease caption size").performClick()
        assertEquals(-2, lastDelta)
    }

    @Test
    fun partialCaptionShowsOriginalAndUpdatingLabel() {
        val state = CaptionUiState(
            captions = listOf(
                sampleCaption(
                    original = "hallo",
                    translated = null,
                    isFinal = false,
                    status = TranslationStatus.NOT_REQUESTED
                )
            ),
            sessionState = SessionState.Listening,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("hallo").assertIsDisplayed()
        composeRule.onNodeWithText("Updating…").assertIsDisplayed()
    }

    @Test
    fun accessibilityLabelsExistForControls() {
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = true
        )
        composeRule.setContent {
            Theme {
                CaptionScreen(
                    state = state,
                    onStart = {}, onPause = {}, onResume = {}, onStop = {},
                    onClear = {}, onOpenSettings = {}, onOpenModels = {},
                    onChangeLanguages = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithContentDescription("Start recording").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("More options").assertDoesNotExist()
    }
}
