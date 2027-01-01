package com.livecaption.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Build
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.livecaption.app.core.AppError
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.service.ProcessingDelayState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Owns the sole microphone session; process death never restarts capture. */
class CaptionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Channel<String>(8)
    private val commandMutex = Mutex()
    private lateinit var notificationHelper: NotificationHelper
    private var pipeline: CaptionPipeline? = null
    private var paused = false
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        notificationHelper = NotificationHelper(this)
        notificationHelper.createChannel()
        serviceScope.launch {
            for (action in commands) commandMutex.withLock {
                try {
                    when (action) {
                        NotificationHelper.ACTION_START -> startSession()
                        NotificationHelper.ACTION_PAUSE -> {
                            pipeline?.pause()
                            paused = true
                            updateNotification()
                        }
                        NotificationHelper.ACTION_RESUME -> {
                            check(hasRecordPermission()) { "Microphone permission denied" }
                            pipeline?.resume()
                            paused = false
                            updateNotification()
                        }
                        NotificationHelper.ACTION_STOP -> {
                            pipeline?.stop()
                            stopSelf()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppContainer.captionRepository.setSessionState(SessionState.FatalError(
                        AppError.ResourceFailure("caption service", e.message ?: "Unable to start")
                    ))
                    stopSelf()
                }
            }
        }
        serviceScope.launch {
            AppContainer.captionRepository.sessionState.collect { state ->
                if (state is SessionState.FatalError && pipeline != null) {
                    // Finish queued speech and translations before cancelling the service scope.
                    try {
                        pipeline?.stop()
                    } finally {
                        stopSelf()
                    }
                }
            }
        }
        serviceScope.launch {
            AppContainer.processingDelayed.collectLatest {
                if (foreground) updateNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == NotificationHelper.ACTION_START) {
            if (!hasRecordPermission()) {
                AppContainer.captionRepository.setSessionState(SessionState.FatalError(AppError.MicrophonePermissionDenied))
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                ServiceCompat.startForeground(this, NotificationHelper.NOTIFICATION_ID,
                    notificationHelper.buildNotification(
                        paused,
                        AppContainer.glassesLifecycle.state.value.inputSource,
                        AppContainer.processingDelayed.value
                    ),
                    foregroundServiceType())
                foreground = true
            } catch (e: Exception) {
                AppContainer.captionRepository.setSessionState(SessionState.FatalError(
                    AppError.ResourceFailure("foreground service", e.message ?: "Cannot start microphone service")))
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (action == null || (!foreground && action != NotificationHelper.ACTION_START)) stopSelf()
        else if (!commands.trySend(action).isSuccess && action == NotificationHelper.ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    private suspend fun startSession() {
        if (pipeline != null) return
        if (!AppContainer.glassesLifecycle.canStartCapture()) {
            AppContainer.captionRepository.setSessionState(
                SessionState.FatalError(
                    AppError.ResourceFailure(
                        "smart glasses",
                        "Connect glasses and verify microphone availability before starting capture"
                    )
                )
            )
            stopSelf()
            return
        }
        // Finish creation even if destruction arrives, so onDestroy can release the acquired guard.
        withContext(NonCancellable) {
            pipeline = AppContainer.createPipeline(serviceScope)
        }
        if (!AppContainer.glassesLifecycle.canStartCapture() ||
            AppContainer.captionRepository.sessionState.value is SessionState.FatalError
        ) {
            stopSelf()
            return
        }
        pipeline?.start()
    }

    private fun foregroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    }

    private fun updateNotification() {
        if (foreground) getSystemService(android.app.NotificationManager::class.java)
            .notify(
                NotificationHelper.NOTIFICATION_ID,
                notificationHelper.buildNotification(
                    paused,
                    AppContainer.glassesLifecycle.state.value.inputSource,
                    AppContainer.processingDelayed.value
                )
            )
    }

    private fun hasRecordPermission() = ContextCompat.checkSelfPermission(this,
        android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        commands.cancel()
        serviceScope.cancel()
        // Application scope outlives the service and joins cancelled native work before releasing it.
        AppContainer.applicationScope.launch {
            commandMutex.withLock {
                val failed = AppContainer.captionRepository.sessionState.value as? SessionState.FatalError
                val ownedPipeline = pipeline
                try { ownedPipeline?.stop() } finally {
                    pipeline = null
                    if (ownedPipeline != null) AppContainer.releaseSession()
                    if (failed != null) AppContainer.captionRepository.setSessionState(failed)
                }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
