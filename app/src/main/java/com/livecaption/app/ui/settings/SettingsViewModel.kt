package com.livecaption.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SettingsViewModel : ViewModel() {
    val settings = AppContainer.settingsRepository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings.DEFAULT)
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    fun update(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch {
            try {
                AppContainer.settingsRepository.update(transform)
                _error.value = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "Cannot save settings" }
        }
    }
}
