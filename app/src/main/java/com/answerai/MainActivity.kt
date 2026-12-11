package com.answerai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.answerai.service.AssistantService
import com.answerai.ui.AppScaffold
import com.answerai.ui.MainViewModel
import com.answerai.ui.theme.AnswerAITheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            AssistantService.start(this, result.resultCode, data)
        } else {
            viewModel.showMessage("Screen capture permission was not granted.")
        }
    }

    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // The assistant works without it (the notification is just hidden), so continue either way.
        viewModel.refreshPermissions()
        requestScreenCapture()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AnswerAITheme {
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPermissions() }
                val message by viewModel.message.collectAsState()
                var showOverlayRationale by remember { mutableStateOf(false) }

                AppScaffold(
                    viewModel = viewModel,
                    message = message,
                    onMessageShown = viewModel::messageShown,
                    showOverlayRationale = showOverlayRationale,
                    onDismissOverlayRationale = { showOverlayRationale = false },
                    onStart = { if (needsOverlayPermission()) showOverlayRationale = true else startFlow() },
                    onStop = { AssistantService.stop(this) },
                    onRefresh = {
                        startService(
                            Intent(this, AssistantService::class.java).setAction(AssistantService.ACTION_REFRESH),
                        )
                    },
                    onOpenOverlaySettings = { openOverlaySettings() },
                    onOpenNotificationSettings = { openNotificationSettings() },
                    onOpenAccessibilitySettings = { openAccessibilitySettings() },
                    onOpenAppInfo = { openAppInfo() },
                )
            }
        }
    }

    private fun needsOverlayPermission() = !Settings.canDrawOverlays(this)

    private fun startFlow() {
        if (!viewModel.settings.value.hasApiKey) {
            viewModel.showMessage("Add your Gemini API key in Settings first.")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestScreenCapture()
        }
    }

    /** Official consent dialog; the result is handed to the foreground service. */
    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    /** Android 13+ shows the permission prompt only twice; after that the user must use app settings. */
    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    /** Android 13+ blocks accessibility for sideloaded apps until "Allow restricted settings" is chosen here. */
    private fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun openOverlaySettings() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
        )
    }
}
