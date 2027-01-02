package com.livecaption.app

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.ui.models.ModelUiState
import com.livecaption.app.ui.settings.SettingsScreen
import com.livecaption.app.ui.theme.Theme
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsOfferOptionalWhisperAccuracyUpgrades() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = ModelManager(context).loadManifest()

        composeRule.setContent {
            Theme {
                SettingsScreen(
                    settings = UserSettings.DEFAULT,
                    error = null,
                    onUpdate = {},
                    onBack = {},
                    modelState = ModelUiState(models = models)
                )
            }
        }

        composeRule.onNodeWithContentDescription("Install Bergamot (Dutch → English)")
            .assertExists()
        composeRule.onNodeWithContentDescription("Install Whisper Tiny Multilingual (INT8)").assertExists()
        composeRule.onNodeWithContentDescription("Install Whisper Base Multilingual (INT8)").assertExists()
        composeRule.onNodeWithContentDescription("Install Whisper Small Multilingual (INT8)").assertExists()
        composeRule.onNodeWithContentDescription("Prefer higher caption accuracy").assertIsOn()
        composeRule.onNodeWithText("Lens update interval").assertExists()
        composeRule.onNodeWithText("Final caption reading time").assertExists()
    }
}
