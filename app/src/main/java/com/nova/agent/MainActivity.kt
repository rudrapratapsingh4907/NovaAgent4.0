package com.nova.agent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nova.agent.ui.AgentScreen
import com.nova.agent.ui.AgentViewModel
import com.nova.agent.ui.theme.NovaAgentTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            NovaAgentTheme {
                val vm: AgentViewModel = viewModel()
                var showPermissionNotice by remember { mutableStateOf(false) }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        showPermissionNotice = false
                        vm.toggleListening()
                    } else {
                        showPermissionNotice = true
                    }
                }

                LaunchedEffect(Unit) {
                    // Check quietly; only prompt when user taps mic
                    showPermissionNotice = false
                }

                AgentScreen(
                    viewModel = vm,
                    showMicDeniedNotice = showPermissionNotice,
                    onDismissMicNotice = { showPermissionNotice = false },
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
}
