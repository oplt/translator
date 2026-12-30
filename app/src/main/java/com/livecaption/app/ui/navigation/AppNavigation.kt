package com.livecaption.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.ui.caption.*
import com.livecaption.app.ui.models.*
import com.livecaption.app.ui.settings.*

@Composable
fun AppNavigation(onStartRequested: () -> Unit, onPauseRequested: () -> Unit,
    onResumeRequested: () -> Unit, onStopRequested: () -> Unit) {
    var page by rememberSaveable { mutableStateOf("captions") }
    val captions: CaptionViewModel = viewModel()
    val models: ModelViewModel = viewModel()
    val settings: SettingsViewModel = viewModel()
    val state by captions.state.collectAsStateWithLifecycle()
    val modelState by models.state.collectAsStateWithLifecycle()
    val preferences by settings.settings.collectAsStateWithLifecycle()
    val error by settings.error.collectAsStateWithLifecycle()
    BackHandler(enabled = page != "captions") { page = "captions" }
    when (page) {
        "models" -> ModelScreen(modelState,
            state.sessionState == SessionState.Listening || state.sessionState == SessionState.Preparing ||
                state.sessionState == SessionState.Paused || state.sessionState == SessionState.Stopping,
            models::download, models::delete, models::cancelDownload, { page = "captions" })
        "settings" -> SettingsScreen(preferences, error, settings::update, { page = "captions" })
        else -> CaptionScreen(state, onStartRequested, onPauseRequested, onResumeRequested, onStopRequested,
            captions::clear, { page = "settings" }, { page = "models" }, captions::changeLanguages)
    }
}
