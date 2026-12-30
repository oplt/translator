package com.livecaption.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livecaption.app.core.AppError
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.service.CaptionService
import com.livecaption.app.ui.navigation.AppNavigation
import com.livecaption.app.ui.theme.Theme

/**
 * Compose entry point.
 * - Edge-to-edge layout
 * - Runtime RECORD_AUDIO and POST_NOTIFICATIONS permission handling
 * - Starts CaptionService only from an explicit visible user action
 */
class MainActivity : ComponentActivity() {

    private var pendingStartAfterPermission by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            hasPermission(Manifest.permission.RECORD_AUDIO)
        if (pendingStartAfterPermission && audioGranted) {
            pendingStartAfterPermission = false
            startCaptionService()
        }
        if (!audioGranted) AppContainer.captionRepository.setSessionState(
            SessionState.FatalError(AppError.MicrophonePermissionDenied))
        pendingStartAfterPermission = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            Theme {
                val sessionState by AppContainer.captionRepository.sessionState
                    .collectAsStateWithLifecycle()

                LaunchedEffect(sessionState) {
                    if (sessionState is SessionState.FatalError) {
                        // Stop service on fatal error
                        stopService(Intent(this@MainActivity, CaptionService::class.java))
                    }
                }

                AppNavigation(
                    onStartRequested = { requestPermissionsAndStart() },
                    onPauseRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_PAUSE) },
                    onResumeRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_RESUME) },
                    onStopRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_STOP) }
                )
            }
        }
    }

    private fun requestPermissionsAndStart() {
        val missing = buildList {
            if (!hasPermission(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (missing.isEmpty()) {
            startCaptionService()
        } else {
            pendingStartAfterPermission = true
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startCaptionService() {
        val intent = Intent(this, CaptionService::class.java).apply {
            action = com.livecaption.app.service.NotificationHelper.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            AppContainer.captionRepository.setSessionState(SessionState.FatalError(
                AppError.ResourceFailure("foreground service", e.message ?: "Cannot start")))
        }
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, CaptionService::class.java).apply { this.action = action }
        startService(intent)
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
