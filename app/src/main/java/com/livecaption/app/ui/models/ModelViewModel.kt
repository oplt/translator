package com.livecaption.app.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.di.AppContainer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ModelUiState(
    val models: List<ModelManager.ModelSpec> = emptyList(),
    val installed: Set<String> = emptySet(),
    val downloading: String? = null,
    val progress: ModelManager.DownloadProgress? = null,
    val error: String? = null
)

class ModelViewModel : ViewModel() {
    private val manager = AppContainer.modelManager
    private val _state = MutableStateFlow(ModelUiState())
    val state = _state.asStateFlow()
    private var downloadJob: Job? = null
    init {
        viewModelScope.launch { manager.changes.collect { refresh() } }
    }

    private suspend fun refresh() {
        try {
            val models = withContext(Dispatchers.IO) { manager.loadManifest() }
            val installed = withContext(Dispatchers.IO) { models.filter { manager.isInstalled(it.id) }.map { it.id }.toSet() }
            _state.update { it.copy(models = models, installed = installed) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { _state.update { it.copy(error = e.message ?: "Cannot verify models") } }
    }

    fun download(id: String) {
        if (downloadJob?.isActive == true || AppContainer.isSessionActive()) return
        downloadJob = viewModelScope.launch {
            _state.update { it.copy(downloading = id, progress = null, error = null) }
            try {
                manager.downloadModel(id).collect { progress -> _state.update { it.copy(progress = progress) } }
                refresh()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(error = e.message ?: "Model download failed") } }
            finally { _state.update { it.copy(downloading = null) } }
        }
    }
    fun cancelDownload() { downloadJob?.cancel() }
    fun delete(id: String) {
        if (downloadJob?.isActive == true || AppContainer.isSessionActive()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { check(manager.deleteModel(id)) { "Cannot delete model" } }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(error = e.message ?: "Cannot delete model") } }
        }
    }
}
