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
) {
    val allInstalled: Boolean get() {
        val required = models.filter { it.required }
        return required.isNotEmpty() && required.all { it.id in installed }
    }
    val totalSizeMb: Long get() = models.sumOf { m -> m.files.sumOf { it.sizeBytes ?: 0L } } / 1_000_000L
}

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
            val installed = withContext(Dispatchers.IO) {
                models.filter { manager.isInstalled(it.id) }.map { it.id }.toSet()
            }
            _state.update { it.copy(models = models, installed = installed) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Cannot verify models") }
        }
    }

    fun download(id: String) {
        if (downloadJob?.isActive == true || AppContainer.isSessionActive()) return
        downloadJob = viewModelScope.launch {
            downloadSingle(id)
        }
    }

    fun downloadAll() {
        if (downloadJob?.isActive == true || AppContainer.isSessionActive()) return
        val missing = _state.value.models.filter { it.id !in _state.value.installed }.map { it.id }
        if (missing.isEmpty()) return
        downloadJob = viewModelScope.launch {
            for (id in missing) {
                val ok = downloadSingle(id)
                if (!ok) break
            }
        }
    }

    private suspend fun downloadSingle(id: String): Boolean {
        _state.update { it.copy(downloading = id, progress = null, error = null) }
        return try {
            var failed = false
            manager.downloadModel(id).collect { progress ->
                _state.update { it.copy(progress = progress) }
                if (progress is ModelManager.DownloadProgress.Failed) failed = true
            }
            refresh()
            !failed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Model download failed") }
            false
        } finally {
            _state.update { it.copy(downloading = null) }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun delete(id: String) {
        if (downloadJob?.isActive == true || AppContainer.isSessionActive()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { check(manager.deleteModel(id)) { "Cannot delete model" } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Cannot delete model") }
            }
        }
    }
}
