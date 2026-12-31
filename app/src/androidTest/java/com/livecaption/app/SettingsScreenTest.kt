package com.livecaption.app

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.ui.models.ModelUiState
import com.livecaption.app.ui.settings.SettingsScreen
import com.livecaption.app.ui.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bergamotPackCanBeSelectedForDownloadInSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = ModelManager(context).loadManifest()
        var requestedModel: String? = null

        composeRule.setContent {
            Theme {
                SettingsScreen(
                    settings = UserSettings.DEFAULT,
                    error = null,
                    onUpdate = {},
                    onBack = {},
                    modelState = ModelUiState(models = models),
                    onDownloadModel = { requestedModel = it }
                )
            }
        }

        composeRule.onNodeWithContentDescription("Install Bergamot (Dutch → English)")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals("bergamot-nl-en", requestedModel) }
    }
}
