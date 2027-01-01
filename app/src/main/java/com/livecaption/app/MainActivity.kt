package com.livecaption.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livecaption.app.core.AppError
import com.livecaption.app.di.AppContainer
import com.livecaption.app.domain.model.SessionState
import com.livecaption.app.service.CaptionService
import com.livecaption.app.ui.navigation.AppNavigation
import com.livecaption.app.ui.theme.Theme
import com.livecaption.app.data.glasses.simulator.XgGlassSimulatorAdapter
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Compose entry point.
 * - Edge-to-edge layout
 * - Runtime RECORD_AUDIO and POST_NOTIFICATIONS permission handling with rationale
 * - Starts CaptionService only from an explicit visible user action
 */
class MainActivity : AppCompatActivity() {

    private var pendingStartAfterPermission by mutableStateOf(false)
    private var showMicRationale by mutableStateOf(false)
    private var pendingGlassesConnect by mutableStateOf(false)
    private val simulatorDisplay = MutableStateFlow("")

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
            SessionState.FatalError(AppError.MicrophonePermissionDenied)
        )
        pendingStartAfterPermission = false
    }

    private val glassesPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = glassesPermissions().all { results[it] == true || hasPermission(it) }
        pendingGlassesConnect = false
        if (!granted) {
            AppContainer.glassesLifecycle.reportPermissionDenied(
                "Camera permission denied"
            )
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            AppContainer.glassesLifecycle.connect()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppContainer.configureGlassesConnection(XgGlassSimulatorAdapter(this) { simulatorDisplay.value = it })

        setContent {
            val simulatorText by simulatorDisplay.collectAsStateWithLifecycle()

            if (showMicRationale) {
                Theme {
                    AlertDialog(
                        onDismissRequest = { showMicRationale = false },
                        title = { Text("Microphone access") },
                        text = {
                            Text(
                                "LiveCaption needs microphone access to hear speech and generate captions on your device. Audio is processed locally in memory and never leaves your phone."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showMicRationale = false
                                    launchMissingPermissions()
                                }
                            ) {
                                Text("Allow microphone")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showMicRationale = false }) {
                                Text("Not now")
                            }
                        }
                    )
                }
            }

            AppNavigation(
                onStartRequested = { requestPermissionsAndStart() },
                onPauseRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_PAUSE) },
                onResumeRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_RESUME) },
                onStopRequested = { sendServiceAction(com.livecaption.app.service.NotificationHelper.ACTION_STOP) },
                onOpenAppSettings = { openAppSettings() },
                onRequestGlassesPermissions = { requestGlassesPermissions() },
                simulatorDisplayText = simulatorText
            )
        }
    }

    private fun requestPermissionsAndStart() {
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            showMicRationale = true
            return
        }
        launchMissingPermissions()
    }

    private fun launchMissingPermissions() {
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

    private fun requestGlassesPermissions() {
        val missing = glassesPermissions().filterNot(::hasPermission)
        if (missing.isEmpty()) {
            lifecycleScope.launch {
                AppContainer.glassesLifecycle.connect()
            }
        } else {
            pendingGlassesConnect = true
            glassesPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    // The active simulator adapter binds CameraX; it does not scan for nearby devices.
    private fun glassesPermissions(): List<String> = listOf(Manifest.permission.CAMERA)

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        startActivity(intent)
    }

    private fun startCaptionService() {
        if (!AppContainer.glassesLifecycle.canStartCapture()) {
            AppContainer.captionRepository.setSessionState(
                SessionState.FatalError(
                    AppError.ResourceFailure(
                        "smart glasses",
                        "Connect glasses and verify microphone availability before starting capture"
                    )
                )
            )
            return
        }
        val intent = Intent(this, CaptionService::class.java).apply {
            action = com.livecaption.app.service.NotificationHelper.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            AppContainer.captionRepository.setSessionState(
                SessionState.FatalError(
                    AppError.ResourceFailure("foreground service", e.message ?: "Cannot start")
                )
            )
        }
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, CaptionService::class.java).apply { this.action = action }
        startService(intent)
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
