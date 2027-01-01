package com.livecaption.app.ui.caption

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livecaption.app.core.AppError
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.domain.model.Caption
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.domain.glasses.GlassesLifecycleUiState
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CaptionViewModel : ViewModel() {
    private val repository = AppContainer.captionRepository
    private val settings = AppContainer.settingsRepository
    private val ready = combine(settings.settings.map { it.sourceLanguage }.distinctUntilChanged(),
        AppContainer.modelManager.changes) { source, _ ->
        withContext(Dispatchers.IO) {
            try { AppContainer.modelManager.areModelsInstalled(source) }
            catch (_: IOException) { false }
        }
    }
    val state = combine(repository.captions, repository.sessionState, repository.audioLevel,
        settings.settings, ready, AppContainer.glassesLifecycle.state,
        AppContainer.processingDelayed) { values ->
        val captions = values[0] as List<Caption>
        val session = values[1] as SessionState
        val level = values[2] as Float
        val preferences = values[3] as UserSettings
        val modelsReady = values[4] as Boolean
        val glasses = values[5] as GlassesLifecycleUiState
        val processingDelayed = values[6] as Boolean
        CaptionUiState(captions.takeLast(preferences.captionHistoryLimit), session,
            preferences.sourceLanguage, preferences.targetLanguage, level, modelsReady, preferences,
            glasses.inputSource, processingDelayed, glasses.connection)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CaptionUiState())

    fun clear() { viewModelScope.launch { repository.clearHistory() } }

    fun changeLanguages(source: Language, target: Language) {
        if (AppContainer.isSessionActive() || target != Language.ENGLISH || source !in Language.ALL) return
        viewModelScope.launch {
            try {
                settings.update { current ->
                    val updatedRecent = (listOf(source.bcp47Tag) + current.recentSourceLanguages)
                        .distinct()
                        .take(4)
                    current.copy(
                        sourceLanguage = source,
                        targetLanguage = target,
                        recentSourceLanguages = updatedRecent
                    )
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                repository.setSessionState(SessionState.RecoverableError(
                    AppError.ResourceFailure("settings", e.message ?: "Cannot save languages")))
            }
        }
    }

    fun changeFontSize(deltaSp: Int) {
        viewModelScope.launch {
            try {
                settings.update { current ->
                    current.copy(fontSizeSp = (current.fontSizeSp + deltaSp).coerceIn(10, 32))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Non-fatal UI preference tweak */ }
        }
    }
}
