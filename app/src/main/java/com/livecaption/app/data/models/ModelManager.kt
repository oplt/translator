package com.livecaption.app.data.models

import android.content.Context
import android.app.ActivityManager
import com.livecaption.app.core.AppConfig
import com.livecaption.app.core.AppError
import com.livecaption.app.domain.model.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Installs only manifest files, with bounded HTTPS transfers and SHA-256 verification. */
class ModelManager(context: Context, private val sessionActive: () -> Boolean = { false }) {
    private val context = context.applicationContext
    private val mutex = Mutex()
    private val modelsRoot get() = File(context.filesDir, AppConfig.MODELS_DIR_NAME)
    private val _changes = MutableStateFlow(0)
    val changes = _changes.asStateFlow()
    val isLowRamDevice: Boolean get() = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true

    data class ModelSpec(
        val id: String, val type: String, val displayName: String, val license: String,
        val archiveUrl: String?, val archiveSha256: String?, val archiveSizeBytes: Long?,
        val files: List<FileSpec>,
        val required: Boolean = true,
        val tier: String = "standard",
        val requiresHighMemory: Boolean = false
    ) {
        fun isNeededFor(source: Language): Boolean {
            require(source.supportsAsr) { "Unsupported caption source language" }
            return required && (type == "vad" || type == "asr" ||
                (type == "translation" && id == "bergamot-${source.bcp47Tag}-en"))
        }
    }
    data class FileSpec(val name: String, val sha256: String, val url: String? = null, val sizeBytes: Long? = null)
    sealed interface DownloadProgress {
        data class InProgress(val bytesDownloaded: Long, val totalBytes: Long?) : DownloadProgress
        data object Verifying : DownloadProgress
        data class Completed(val modelId: String) : DownloadProgress
        data class Failed(val error: AppError) : DownloadProgress
    }

    fun loadManifest(): List<ModelSpec> {
        val root = context.assets.open(AppConfig.MODELS_MANIFEST_ASSET).bufferedReader().use {
            JSONObject(it.readText())
        }
        require(root.getInt("version") == 1)
        val models = root.getJSONArray("models")
        return List(models.length()) { index ->
            val model = models.getJSONObject(index)
            val files = model.getJSONArray("files")
            ModelSpec(
                safeName(model.getString("id")), model.getString("type"),
                model.getString("displayName"), model.getString("license"), null, null, null,
                List(files.length()) { i ->
                    val f = files.getJSONObject(i)
                    val hash = f.getString("sha256")
                    require(hash.matches(Regex("[a-f0-9]{64}")))
                    val size = f.getLong("sizeBytes")
                    require(size in 1..MAX_FILE_BYTES)
                    val url = f.getString("url")
                    require(URL(url).protocol == "https")
                    FileSpec(safeName(f.getString("name")), hash, url, size)
                },
                required = model.optBoolean("required", true),
                tier = model.optString("tier", "standard"),
                requiresHighMemory = model.optBoolean("requiresHighMemory")
            )
        }.also { require(it.map { m -> m.id }.distinct().size == it.size) }
    }

    /**
     * Checks whether [modelId] is installed. Uses the trusted install record and file
     * metadata across normal starts unless [forceVerify] is true or metadata has changed,
     * in which case full SHA-256 verification is performed.
     */
    fun isInstalled(modelId: String, forceVerify: Boolean = false): Boolean {
        val spec = loadManifest().firstOrNull { it.id == modelId } ?: return false
        val modelDir = File(modelsRoot, spec.id)
        if (!forceVerify && hasValidInstallRecord(spec, modelDir)) {
            return true
        }
        val verified = spec.files.all { specFile ->
            val file = File(modelDir, specFile.name)
            file.isFile && file.length() == specFile.sizeBytes && sha256(file) == specFile.sha256
        }
        if (verified) {
            writeInstallRecord(spec, modelDir)
        } else {
            File(modelDir, VERIFIED_RECORD_FILE).delete()
        }
        return verified
    }

    /** Forces full SHA-256 verification for [modelId] and refreshes its install record. */
    suspend fun verifyInstalled(modelId: String): Boolean = mutex.withLock {
        isInstalled(modelId, forceVerify = true)
    }

    fun hasQualityAsrModel(): Boolean =
        loadManifest().any { it.type == "asr" && it.tier == "quality" }

    fun resolveAsrModel(preferQuality: Boolean, isLowRam: Boolean = false): ModelSpec {
        val asrModels = loadManifest().filter { it.type == "asr" && (!isLowRam || !it.requiresHighMemory) }
        if (preferQuality) {
            // The manifest lists quality models in preference order.
            asrModels.firstOrNull { it.tier == "quality" && isInstalled(it.id) }?.let { return it }
        }
        return asrModels.firstOrNull { it.tier == "standard" && isInstalled(it.id) }
            ?: asrModels.last { isInstalled(it.id) }
    }

    fun modelsNeededFor(source: Language): List<ModelSpec> =
        loadManifest().filter { it.type == "asr" || it.isNeededFor(source) }

    fun areModelsInstalled(source: Language): Boolean {
        val models = modelsNeededFor(source)
        val installed = models.filter { isInstalled(it.id) }.map { it.id }.toSet()
        return (source == Language.ENGLISH || models.any { it.type == "translation" }) &&
            ModelRequirements.isSatisfied(models, installed, isLowRamDevice)
    }

    suspend fun <T> withInstalledModels(source: Language, block: (List<ModelSpec>) -> T): T = mutex.withLock {
        val needed = modelsNeededFor(source)
        check(source == Language.ENGLISH || needed.any { it.type == "translation" }) {
            "No offline translation model for ${source.displayName}"
        }
        val installed = needed.filter { isInstalled(it.id) }.map { it.id }.toSet()
        check(ModelRequirements.isSatisfied(needed, installed, isLowRamDevice)) {
            "Download or repair the offline models for ${source.displayName} first"
        }
        block(needed)
    }

    fun downloadModel(modelId: String): Flow<DownloadProgress> = flow {
        mutex.withLock {
            val spec = loadManifest().firstOrNull { it.id == modelId }
                ?: error("Unknown model")
            check(!sessionActive()) { "Stop captioning before changing models" }
            val tempDir = File(modelsRoot, "${spec.id}.tmp")
            try {
                if (isInstalled(spec.id)) {
                    emit(DownloadProgress.Completed(spec.id))
                    return@withLock
                }
                val total = spec.files.sumOf { requireNotNull(it.sizeBytes) }
                check(context.filesDir.usableSpace > total + 20_000_000L) { "Insufficient storage" }
                tempDir.deleteRecursively()
                check(tempDir.mkdirs()) { "Cannot create model directory" }
                var completed = 0L
                for (file in spec.files) {
                    downloadFile(file, File(tempDir, file.name)) { bytes ->
                        emit(DownloadProgress.InProgress(completed + bytes, total))
                    }
                    emit(DownloadProgress.Verifying)
                    check(sha256(File(tempDir, file.name)) == file.sha256) { "Checksum mismatch: ${file.name}" }
                    completed += requireNotNull(file.sizeBytes)
                }
                currentCoroutineContext().ensureActive()
                writeInstallRecord(spec, tempDir)
                val target = File(modelsRoot, spec.id)
                check(!target.exists() || target.deleteRecursively()) { "Cannot replace damaged model" }
                check(tempDir.renameTo(target)) { "Cannot install verified model" }
                _changes.value++
                emit(DownloadProgress.Completed(spec.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(DownloadProgress.Failed(AppError.ModelUnavailable(spec.id, e.message ?: "Download failed")))
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun deleteModel(modelId: String): Boolean = mutex.withLock {
        check(!sessionActive()) { "Stop captioning before deleting models" }
        val spec = loadManifest().firstOrNull { it.id == modelId } ?: return@withLock false
        val deleted = File(modelsRoot, spec.id).deleteRecursively()
        _changes.value++
        deleted
    }

    private suspend fun downloadFile(spec: FileSpec, dest: File, progress: suspend (Long) -> Unit) {
        var url = URL(requireNotNull(spec.url))
        var redirects = 0
        while (true) {
            require(url.protocol == "https") { "Model download requires HTTPS" }
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            try {
                val code = connection.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    check(++redirects <= 5) { "Too many download redirects" }
                    url = URL(url, connection.getHeaderField("Location") ?: error("Missing redirect"))
                    continue
                }
                check(code == HttpURLConnection.HTTP_OK) { "Model server returned HTTP $code" }
                var bytes = 0L
                var lastProgress = 0L
                connection.inputStream.use { input ->
                    dest.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            check(bytes <= requireNotNull(spec.sizeBytes)) { "Model exceeds expected size" }
                            output.write(buffer, 0, count)
                            if (bytes - lastProgress >= 256 * 1024) {
                                progress(bytes)
                                lastProgress = bytes
                            }
                        }
                    }
                }
                check(bytes == spec.sizeBytes) { "Incomplete model download" }
                progress(bytes)
                return
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun safeName(value: String): String {
        require(value.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]*")))
        return value
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasValidInstallRecord(spec: ModelSpec, modelDir: File): Boolean {
        val recordFile = File(modelDir, VERIFIED_RECORD_FILE)
        if (!recordFile.isFile) return false
        return try {
            val root = JSONObject(recordFile.readText())
            if (root.optInt("version") != 1 || root.optString("modelId") != spec.id) return false
            val filesJson = root.optJSONArray("files") ?: return false
            if (filesJson.length() != spec.files.size) return false
            val recorded = HashMap<String, JSONObject>(filesJson.length())
            for (i in 0 until filesJson.length()) {
                val entry = filesJson.getJSONObject(i)
                recorded[entry.getString("name")] = entry
            }
            spec.files.all { specFile ->
                val entry = recorded[specFile.name] ?: return@all false
                val file = File(modelDir, specFile.name)
                file.isFile &&
                    file.length() == specFile.sizeBytes &&
                    entry.optString("sha256") == specFile.sha256 &&
                    entry.optLong("sizeBytes") == specFile.sizeBytes &&
                    entry.optLong("lastModified") == file.lastModified()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun writeInstallRecord(spec: ModelSpec, modelDir: File) {
        try {
            val filesJson = JSONArray()
            for (specFile in spec.files) {
                val file = File(modelDir, specFile.name)
                filesJson.put(
                    JSONObject()
                        .put("name", specFile.name)
                        .put("sizeBytes", specFile.sizeBytes)
                        .put("sha256", specFile.sha256)
                        .put("lastModified", file.lastModified())
                )
            }
            val root = JSONObject()
                .put("version", 1)
                .put("modelId", spec.id)
                .put("files", filesJson)
            File(modelDir, VERIFIED_RECORD_FILE).writeText(root.toString())
        } catch (_: Exception) {
            // Best-effort cache; missing record safely falls back to SHA-256 verification.
        }
    }

    private companion object {
        const val MAX_FILE_BYTES = 300_000_000L
        const val VERIFIED_RECORD_FILE = ".verified.json"
    }
}
