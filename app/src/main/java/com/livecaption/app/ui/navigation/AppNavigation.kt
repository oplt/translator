package com.livecaption.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.ui.caption.*
import com.livecaption.app.ui.models.*
import com.livecaption.app.ui.settings.*
import com.livecaption.app.ui.theme.Theme

@Composable
fun AppNavigation(
    onStartRequested: () -> Unit,
    onPauseRequested: () -> Unit,
    onResumeRequested: () -> Unit,
    onStopRequested: () -> Unit,
    onOpenAppSettings: () -> Unit = {}
) {
    var page by rememberSaveable { mutableStateOf("captions") }
    val captions: CaptionViewModel = viewModel()
    val models: ModelViewModel = viewModel()
    val settings: SettingsViewModel = viewModel()
    val state by captions.state.collectAsStateWithLifecycle()
    val modelState by models.state.collectAsStateWithLifecycle()
    val preferences by settings.settings.collectAsStateWithLifecycle()
    val error by settings.error.collectAsStateWithLifecycle()

    val currentModels = modelState.models.filter {
        it.isNeededFor(preferences.sourceLanguage) || it.type == "asr"
    }
    val currentModelState = modelState.copy(models = currentModels)

    val useDarkTheme = isSystemInDarkTheme() || preferences.darkCaptionSurface
    val sessionActive = state.sessionState == SessionState.Listening ||
        state.sessionState == SessionState.Preparing ||
        state.sessionState == SessionState.Paused ||
        state.sessionState == SessionState.Stopping

    Theme(darkTheme = useDarkTheme) {
        BackHandler(enabled = page != "captions") { page = "captions" }
        when (page) {
            "models" -> ModelScreen(
                state = currentModelState,
                sessionActive = sessionActive,
                onDownload = models::download,
                onDelete = models::delete,
                onCancel = models::cancelDownload,
                onBack = { page = "captions" },
                onDownloadAll = { models.downloadAll(currentModelState.missingRequired.map { it.id }) }
            )
            "settings" -> SettingsScreen(
                settings = preferences,
                error = error,
                onUpdate = settings::update,
                onBack = { page = "captions" },
                modelState = modelState,
                sessionActive = sessionActive,
                onDownloadModel = models::download,
                onDeleteModel = models::delete,
                onCancelDownload = models::cancelDownload
            )
            else -> CaptionScreen(
                state = state,
                onStart = onStartRequested,
                onPause = onPauseRequested,
                onResume = onResumeRequested,
                onStop = onStopRequested,
                onClear = captions::clear,
                onOpenSettings = { page = "settings" },
                onOpenModels = { page = "models" },
                onChangeLanguages = captions::changeLanguages,
                onChangeFontSize = captions::changeFontSize,
                onOpenAppSettings = onOpenAppSettings
            )
        }
    }
}
