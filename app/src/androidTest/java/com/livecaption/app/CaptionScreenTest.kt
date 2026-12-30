package com.livecaption.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.TranslationStatus
import com.livecaption.app.ui.caption.CaptionScreen
import com.livecaption.app.ui.caption.CaptionUiState
import com.livecaption.app.ui.theme.Theme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose instrumentation tests for CaptionScreen.
 * Assumes CaptionScreen accepts:
 *   state: CaptionUiState,
 *   onStart, onPause, onResume, onStop, onClear: () -> Unit,
 *   onOpenSettings, onOpenModels: () -> Unit,
 *   onChangeLanguages: (Language, Language) -> Unit
 */
class CaptionScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleCaption(
        segmentId: String = "seg1",
        original: String = "hallo",
        translated: String? = "hello",
        isFinal: Boolean = true,
        status: TranslationStatus = TranslationStatus.COMPLETED
    ) = Caption(
        sessionId = "s1", segmentId = segmentId, revision = 1,
        createdAtMs = 0, updatedAtMs = 0,
        originalText = original, translatedText = translated,
        sourceLanguage = Language.DUTCH, targetLanguage = Language.ENGLISH,
        isFinal = isFinal, translationStatus = status
    )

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
            modelsReady = false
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
        composeRule.onNodeWithText("Microphone permission denied", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun modelsNotReadyStateDisplaysGuidance() {
        val state = CaptionUiState(
            sessionState = SessionState.Idle,
            modelsReady = false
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
        composeRule.onNodeWithText("Download the speech models from Models before starting.").assertIsDisplayed()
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
    fun partialCaptionShowsOriginalAndPendingTranslation() {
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
        composeRule.onNodeWithContentDescription("Models").assertIsDisplayed()
    }
}
