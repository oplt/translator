package com.livecaption.app

import android.os.Debug
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.audio.SegmentationProfile
import com.livecaption.app.data.audio.VoiceActivityDetector
import com.livecaption.app.data.models.ModelManager
import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.data.speech.SherpaRecognizer
import com.livecaption.app.domain.model.AudioFrame
import com.livecaption.app.domain.model.Language
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicit opt-in corpus replay using the app's native VAD and offline recognizer. */
class SpeechReplayTest {
    @Test
    fun replayCorpus() {
        val runId = InstrumentationRegistry.getArguments().getString("phase4Replay")
        assumeTrue(runId != null)
        requireNotNull(runId)
        require(runId.matches(Regex("[a-f0-9]{32}")))
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val root = File(context.cacheDir, "speech-replay/$runId")
            val config = JSONObject(File(root, "input.json").readText())
            check(config.getString("run_id") == runId)
            val tuning = config.getJSONObject("profile")
            val profile = SegmentationProfile(
                tuning.getDouble("threshold").toFloat(), tuning.getInt("min_speech_ms"),
                tuning.getInt("min_silence_ms"), tuning.getInt("pre_roll_ms"),
                tuning.getBoolean("retain_short_continuation"),
                tuning.optInt("forced_cut_overlap_ms", 0),
                tuning.optInt("max_segment_ms", AppConfig.MAX_SEGMENT_DURATION_MS)
            )
            val manager = ModelManager(context)
            check(manager.isInstalled("silero-vad")) { "Install or repair the verified Silero model before replay." }
            val modelRoot = File(context.filesDir, AppConfig.MODELS_DIR_NAME)
            val vadOnly = config.optBoolean("vad_only")
            val modelFiles = if (vadOnly) emptyList() else verifiedModelFiles(config, manager, modelRoot)
            val detector = VoiceActivityDetector(File(modelRoot, "silero-vad/silero_vad.onnx").path, profile = profile)
            val recognizer = if (vadOnly) null else SherpaRecognizer(
                modelFiles[0].path, modelFiles[1].path, modelFiles[2].path,
                numThreads = tuning.getInt("threads"),
                tailPaddingFrames = tuning.optInt("whisper_tail_padding_frames", AppConfig.WHISPER_TAIL_PADDING_FRAMES)
            )
            val rows = JSONArray()
            val cases = config.getJSONArray("fixtures")
            try {
                for (i in 0 until cases.length()) {
                    val fixture = cases.getJSONObject(i)
                    val id = fixture.getString("id")
                    require(id.matches(Regex("[a-zA-Z0-9_-]+")))
                    val language = requireNotNull(Language.fromTag(fixture.getString("language")))
                    val pcm = readPcm(File(root, "$id.pcm"), fixture.getString("pcm_sha256"))
                    val prepareStart = System.nanoTime()
                    recognizer?.prepare(language)
                    val prepareMs = elapsedMs(prepareStart)
                    rows.put(replay(id, pcm, detector, recognizer).put("prepare_ms", prepareMs))
                }
            } finally {
                recognizer?.release()
            }
            File(root, "result.json").writeText(JSONObject()
                .put("run_id", config.getString("run_id"))
                .put("model_bytes", modelFiles.sumOf { it.length() })
                .put("results", rows).toString())
        }
    }

    private fun verifiedModelFiles(config: JSONObject, manager: ModelManager, root: File): List<File> {
        val modelId = config.getString("model_id")
        val modelNames = listOf("encoder", "decoder", "tokens").map(config::getString)
        require((modelNames + modelId).all { it.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*")) })
        val directory = File(root, modelId)
        require(directory.canonicalFile.parentFile == root.canonicalFile)
        val modelFiles = modelNames.map { File(directory, it) }
        val pins = config.optJSONObject("local_model_sha256")
        if (pins == null) {
            val model = manager.loadManifest().single { it.id == modelId && it.type == "asr" }
            check(modelNames.all { name -> model.files.any { it.name == name } } && manager.isInstalled(modelId)) {
                "Install or repair the verified ASR model before replay."
            }
        } else {
            for (file in modelFiles) {
                require(file.canonicalFile.parentFile == directory.canonicalFile)
                check(file.isFile && sha256(file) == pins.getString(file.name)) {
                    "A pinned local replay candidate is missing or changed: ${file.name}"
                }
            }
        }
        return modelFiles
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
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private suspend fun replay(
        id: String, pcm: ShortArray, detector: VoiceActivityDetector, recognizer: SherpaRecognizer?
    ): JSONObject {
        val records = JSONArray()
        val stabilizer = CaptionStabilizer()
        var decodeMs = 0L
        var peakPss = Debug.getPss()
        val cpu = Process.getElapsedCpuTime()
        val started = System.nanoTime()
        detector.segments(id, frames(pcm), partialIntervalMs = { null }).collect { segment ->
            check(segment.isFinal)
            val beforeDecode = System.nanoTime()
            val result = recognizer?.recognize(segment)
            if (result != null) {
                decodeMs += elapsedMs(beforeDecode)
                peakPss = maxOf(peakPss, Debug.getPss())
            }
            val stabilized = result?.let { stabilizer.stabilize(it, Language.ENGLISH)?.originalText } ?: ""
            records.put(JSONObject().put("source", result?.text ?: "")
                .put("stabilized_source", stabilized)
                .put("start_ms", segment.startTimestampMs).put("end_ms", segment.endTimestampMs)
                .put("forced_cut", segment.forcedCut))
        }
        val wallMs = elapsedMs(started)
        return JSONObject().put("id", id).put("segments", records)
            .put("audio_ms", pcm.size * 1_000L / AppConfig.SAMPLE_RATE_HZ).put("decode_ms", decodeMs)
            .put("replay_ms", wallMs).put("cpu_ms", Process.getElapsedCpuTime() - cpu)
            .put("peak_sampled_pss_kib", peakPss).put("input_rms", AudioFrame.computeRms(pcm).toDouble())
            .put("input_clipped_samples", pcm.count { it == Short.MIN_VALUE || it == Short.MAX_VALUE })
    }

    private fun frames(pcm: ShortArray) = flow {
        for (start in pcm.indices step AppConfig.FRAME_SAMPLES) {
            val end = minOf(start + AppConfig.FRAME_SAMPLES, pcm.size)
            emit(AudioFrame(AppConfig.SAMPLE_RATE_HZ, pcm.copyOfRange(start, end),
                end * 1_000L / AppConfig.SAMPLE_RATE_HZ, 0f))
        }
    }

    private fun readPcm(file: File, expectedSha256: String): ShortArray {
        require(file.length() in 2..(60L * AppConfig.SAMPLE_RATE_HZ * AppConfig.BYTES_PER_SAMPLE))
        val bytes = file.readBytes()
        require(bytes.size % AppConfig.BYTES_PER_SAMPLE == 0)
        check(MessageDigest.getInstance("SHA-256").digest(bytes).toHex() == expectedSha256) {
            "Fixture PCM changed during transfer."
        }
        return ShortArray(bytes.size / AppConfig.BYTES_PER_SAMPLE).also {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
        }
    }

    private fun elapsedMs(started: Long) = (System.nanoTime() - started) / 1_000_000L
}
