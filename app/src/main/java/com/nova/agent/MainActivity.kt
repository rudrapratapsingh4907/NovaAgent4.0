package com.nova.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nova.agent.service.NovaOverlayService
import com.nova.agent.ui.AgentScreen
import com.nova.agent.ui.AgentViewModel
import com.nova.agent.ui.theme.NovaAgentTheme

class MainActivity : ComponentActivity() {

    private var hasOverlayPermissionState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasOverlayPermissionState.value = Settings.canDrawOverlays(this)

        setContent {
            NovaAgentTheme {
                val vm: AgentViewModel = viewModel()
                val settings by vm.settings.collectAsState()
                val hasOverlayPermission by hasOverlayPermissionState
                var showPermissionNotice by remember { mutableStateOf(false) }

                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { /* Optional notification permission */ }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        showPermissionNotice = false
                        vm.toggleListening()
                        if (settings.overlayEnabled || settings.wakeWordEnabled) {
                            NovaOverlayService.start(this, NovaOverlayService.ACTION_REFRESH_OVERLAY)
                        }
                    } else {
                        showPermissionNotice = true
                    }
                }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (settings.overlayEnabled || settings.wakeWordEnabled) {
                        NovaOverlayService.start(this@MainActivity, NovaOverlayService.ACTION_REFRESH_OVERLAY)
                    }
                }

                AgentScreen(
                    viewModel = vm,
                    hasOverlayPermission = hasOverlayPermission,
                    showMicDeniedNotice = showPermissionNotice,
                    onDismissMicNotice = { showPermissionNotice = false },
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenOverlaySettings = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    },
                    onMicClick = {
                        val hasPermission = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPermission) {
                            vm.toggleListening()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val canDraw = Settings.canDrawOverlays(this)
        hasOverlayPermissionState.value = canDraw
        val controller = (application as NovaApplication).controller
        if (controller.settings.value.overlayEnabled || controller.settings.value.wakeWordEnabled) {
            NovaOverlayService.start(this, NovaOverlayService.ACTION_REFRESH_OVERLAY)
        }
    }
}
