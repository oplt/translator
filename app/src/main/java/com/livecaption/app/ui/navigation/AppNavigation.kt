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
import com.livecaption.app.ui.glasses.*
import com.livecaption.app.ui.theme.Theme
import com.livecaption.app.di.AppContainer
import com.livecaption.app.data.glasses.simulator.XgGlassSimulatorAdapter
import com.livecaption.app.domain.glasses.GlassesLifecycleState

@Composable
fun AppNavigation(
    onStartRequested: () -> Unit,
    onPauseRequested: () -> Unit,
    onResumeRequested: () -> Unit,
    onStopRequested: () -> Unit,
    onOpenAppSettings: () -> Unit = {},
    onRequestGlassesPermissions: () -> Unit = {},
    simulatorDisplayText: String = ""
) {
    var page by rememberSaveable { mutableStateOf("captions") }
    val captions: CaptionViewModel = viewModel()
    val models: ModelViewModel = viewModel()
    val settings: SettingsViewModel = viewModel()
    val glasses: GlassesViewModel = viewModel()
    val state by captions.state.collectAsStateWithLifecycle()
    val modelState by models.state.collectAsStateWithLifecycle()
    val preferences by settings.settings.collectAsStateWithLifecycle()
    val error by settings.error.collectAsStateWithLifecycle()
    val glassesState by glasses.state.collectAsStateWithLifecycle()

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
            "glasses" -> {
                GlassesScreen(
                    state = glassesState,
                    onBack = { page = "captions" },
                    onDisconnect = glasses::disconnect,
                    onSelectPhone = glasses::selectPhone,
                    onSelectGlasses = glasses::selectGlasses,
                    onRequestPermissions = onRequestGlassesPermissions
                )
            }
            else -> CaptionScreen(
                state = state,
                onStart = onStartRequested,
                onPause = onPauseRequested,
                onResume = onResumeRequested,
                onStop = onStopRequested,
                onClear = captions::clear,
                onOpenSettings = { page = "settings" },
                onOpenModels = { page = "models" },
                onOpenGlasses = { page = "glasses" },
                onChangeLanguages = captions::changeLanguages,
                onChangeFontSize = captions::changeFontSize,
                onOpenAppSettings = onOpenAppSettings,
                simulatorDisplayText = simulatorDisplayText.takeIf {
                    glassesState.connection == GlassesLifecycleState.Connected &&
                        AppContainer.glassesDisplay is XgGlassSimulatorAdapter
                }
            )
        }
    }
}
