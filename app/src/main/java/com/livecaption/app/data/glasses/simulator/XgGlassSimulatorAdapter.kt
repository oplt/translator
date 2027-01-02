package com.livecaption.app.data.glasses.simulator

import androidx.appcompat.app.AppCompatActivity
import com.livecaption.app.data.audio.Pcm16StreamNormalizer
import com.livecaption.app.core.AppConfig
import com.livecaption.app.data.glasses.GlassesCaptureHealth
import com.livecaption.app.data.glasses.GlassesCaptureHealthIssue
import com.livecaption.app.domain.audio.AudioSource
import com.livecaption.app.domain.glasses.GlassesCapabilities
import com.livecaption.app.domain.glasses.GlassesConnection
import com.livecaption.app.domain.glasses.ReplaceableGlassesConnection
import com.livecaption.app.domain.glasses.GlassesConnectionState
import com.livecaption.app.domain.glasses.GlassesDisplay
import com.livecaption.app.domain.model.AudioFrame
import com.xgglass.core.AudioEncoding
import com.xgglass.core.MicrophoneOptions
import com.xgglass.core.MicrophoneSession
import com.xgglass.core.ConnectionState
import com.xgglass.device.sim.SimulatorGlassesClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.takeWhile
import com.xgglass.core.AudioChunk
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class XgGlassSimulatorAdapter(
    activity: AppCompatActivity,
    private val maxQueuedChunks: Int = 250,
    displaySink: (String) -> Unit
) : ReplaceableGlassesConnection, GlassesDisplay, AudioSource {
    init { require(maxQueuedChunks > 0) }
    private val client = SimulatorGlassesClient(activity, displaySink = displaySink)
    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<GlassesConnectionState>(
        GlassesConnectionState.Disconnected
    )
    override val state: StateFlow<GlassesConnectionState> = _state.asStateFlow()
    override val capabilities = GlassesCapabilities(
        canCaptureMicrophone = true,
        canDisplayText = true,
        canStreamVideo = true
    )

    @Volatile
    private var microphoneSession: MicrophoneSession? = null
    private val captureHealth = GlassesCaptureHealth(maxQueuedFrames = maxQueuedChunks)
    private val captureStopping = AtomicBoolean(false)

    init {
        observerScope.launch {
            client.state.collect { state ->
                _state.value = when (state) {
                    ConnectionState.Connecting -> GlassesConnectionState.Connecting
                    ConnectionState.Connected -> GlassesConnectionState.Connected
                    ConnectionState.Disconnected -> GlassesConnectionState.Disconnected
                    is ConnectionState.Error ->
                        GlassesConnectionState.Error(state.error.toString())
                }
            }
        }
    }

    override suspend fun connect(): Result<Unit> {
        _state.value = GlassesConnectionState.Connecting
        val result = client.connect()
        return result.fold(
            onSuccess = {
                _state.value = GlassesConnectionState.Connected
                Result.success(Unit)
            },
            onFailure = { error ->
                _state.value = GlassesConnectionState.Error(error.message ?: "Connection failed")
                Result.failure(error)
            }
        )
    }

    override suspend fun disconnect(): Result<Unit> {
        return try {
            stop()
            client.disconnect()
            _state.value = GlassesConnectionState.Disconnected
            Result.success(Unit)
        } catch (error: Exception) {
            _state.value = GlassesConnectionState.Error(error.message ?: "Disconnect failed")
            Result.failure(error)
        }
    }

    override suspend fun start() {
        captureHealth.reset()
        captureStopping.set(false)
        if (_state.value != GlassesConnectionState.Connected) {
            throw IllegalStateException("Glasses must be connected before starting capture")
        }

    }

    override fun frames(): Flow<AudioFrame> = flow {
        if (captureStopping.get()) return@flow
        coroutineScope {
            val session = client.startMicrophone(MicrophoneOptions(
                preferredEncoding = AudioEncoding.PCM_S16_LE,
                preferredSampleRateHz = AppConfig.SAMPLE_RATE_HZ,
                preferredChannelCount = 1
            )).getOrThrow()
            microphoneSession = session
            if (captureStopping.get()) {
                session.stop()
                microphoneSession = null
                return@coroutineScope
            }
            val normalizer = Pcm16StreamNormalizer()
            suspend fun emitFrames(frames: List<AudioFrame>) {
                frames.forEach { frame ->
                    captureHealth.reserveFrame()?.let { issue ->
                        throw IllegalStateException(glassesHealthMessage(issue))
                    }
                    try {
                        emit(frame)
                    } finally {
                        captureHealth.dequeueFrame()
                    }
                }
            }
            val chunks = Channel<Pair<AudioChunk, Long>>(maxQueuedChunks)
            val producerFailure = AtomicReference<Throwable?>()
            val producer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    session.audio.takeWhile { !it.endOfStream }.collect { chunk ->
                        val sent = chunks.trySend(chunk to System.nanoTime())
                        if (sent.isFailure) {
                            val issue = GlassesCaptureHealthIssue.QueueSaturated(maxQueuedChunks)
                            throw IllegalStateException(glassesHealthMessage(issue))
                        }
                    }
                } catch (error: Throwable) {
                    producerFailure.set(error)
                    chunks.close(error)
                } finally {
                    chunks.close()
                }
            }
            try {
                while (true) {
                    producerFailure.get()?.let { throw it }
                    val receive = withTimeoutOrNull(1_500) { chunks.receiveCatching() }
                        ?: throw IllegalStateException(glassesHealthMessage(
                            GlassesCaptureHealthIssue.CallbackStalled
                        ))
                    producerFailure.get()?.let { throw it }
                    val received = receive.getOrNull()
                    if (received == null) {
                        receive.exceptionOrNull()?.let { throw it }
                        if (!captureStopping.get()) {
                            throw IllegalStateException(
                                "Glasses microphone stopped unexpectedly. Speech may have been missed."
                            )
                        }
                        break
                    }
                    val (chunk, callbackNanos) = received
                    captureHealth.checkStalled(callbackNanos)?.let { issue ->
                        throw IllegalStateException(glassesHealthMessage(issue))
                    }
                    captureHealth.observeChunk(chunk.sequence, callbackNanos)?.let { issue ->
                        throw IllegalStateException(glassesHealthMessage(issue))
                    }
                    val encoding = chunk.format.encoding
                    val sampleRate = chunk.format.sampleRateHz ?: session.format.sampleRateHz
                    val channelCount = chunk.format.channelCount ?: session.format.channelCount
                    if (encoding != AudioEncoding.PCM_S16_LE || sampleRate == null ||
                        channelCount == null || chunk.bytes.size % 2 != 0
                    ) {
                        throw IllegalArgumentException("Unsupported simulator audio format")
                    }
                    val samples = ShortArray(chunk.bytes.size / 2)
                    ByteBuffer.wrap(chunk.bytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .asShortBuffer()
                        .get(samples)
                    emitFrames(normalizer.append(samples, sampleRate, channelCount, callbackNanos))
                }
                emitFrames(normalizer.flush())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Deliver the last partial frame before the VAD flushes active speech.
                emitFrames(normalizer.flush())
                throw error
            } finally {
                producer.cancel()
                chunks.cancel()
                session.stop()
                if (microphoneSession === session) microphoneSession = null
            }
        }
    }

    override suspend fun stop() {
        captureStopping.set(true)
        microphoneSession?.stop()
        microphoneSession = null
    }

    override suspend fun cleanup() {
        stop()
    }

    override suspend fun show(text: String): Result<Unit> =
        client.display(text)

    override suspend fun clear(): Result<Unit> =
        client.display("")

    private fun glassesHealthMessage(issue: GlassesCaptureHealthIssue): String = when (issue) {
        is GlassesCaptureHealthIssue.SequenceGap ->
            "Glasses microphone missed frames: expected sequence ${issue.expected}, received ${issue.received}. Speech may have been missed."
        GlassesCaptureHealthIssue.CallbackStalled ->
            "Glasses microphone callbacks stalled. Speech may have been missed."
        is GlassesCaptureHealthIssue.QueueSaturated ->
            "Glasses microphone queue saturated at ${issue.maxFrames} frames. Speech may have been missed."
    }

    override fun releaseObserver() {
        observerScope.cancel()
    }
}
