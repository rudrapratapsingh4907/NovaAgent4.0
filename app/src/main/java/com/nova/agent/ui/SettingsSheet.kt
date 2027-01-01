package com.nova.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.agent.data.AppSettings
import com.nova.agent.ui.theme.AccentCyan
import com.nova.agent.ui.theme.AccentIndigo
import com.nova.agent.ui.theme.BgCard
import com.nova.agent.ui.theme.BgSurface
import com.nova.agent.ui.theme.BorderSoft
import com.nova.agent.ui.theme.ErrorCoral
import com.nova.agent.ui.theme.SuccessGreen
import com.nova.agent.ui.theme.TextPrimary
import com.nova.agent.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: AppSettings,
    isAccessibilityEnabled: Boolean,
    hasOverlayPermission: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onClearChat: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var userName by remember { mutableStateOf(settings.userName) }
    var apiKey by remember { mutableStateOf(settings.geminiApiKey) }
    var model by remember { mutableStateOf(settings.geminiModel) }
    var autoSpeak by remember { mutableStateOf(settings.autoSpeak) }
    var speechRate by remember { mutableFloatStateOf(settings.speechRate) }
    var overlayEnabled by remember { mutableStateOf(settings.overlayEnabled) }
    var wakeWordEnabled by remember { mutableStateOf(settings.wakeWordEnabled) }
    var useScreenVision by remember { mutableStateOf(settings.useScreenVision) }
    var speakStepUpdates by remember { mutableStateOf(settings.speakStepUpdates) }
    var maxAgentSteps by remember { mutableIntStateOf(settings.maxAgentSteps) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BgSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = AccentIndigo,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Agent Settings",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            Spacer(Modifier.height(16.dp))

            // Background & Screen Control card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BgCard)
                    .border(1.dp, AccentCyan.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = AccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Background & Screen Control",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Permission status rows
                PermissionStatusRow(
                    title = "Screen Control (Accessibility)",
                    enabled = isAccessibilityEnabled,
                    buttonLabel = "Enable",
                    onClick = onOpenAccessibilitySettings
                )
                Spacer(Modifier.height(8.dp))
                PermissionStatusRow(
                    title = "Display Over Other Apps",
                    enabled = hasOverlayPermission,
                    buttonLabel = "Allow",
                    onClick = onOpenOverlaySettings
                )

                Spacer(Modifier.height(12.dp))

                SettingSwitchRow(
                    title = "Floating Voice Bubble",
                    subtitle = "Show Nova orb over every app to speak without opening chat",
                    checked = overlayEnabled,
                    onCheckedChange = { overlayEnabled = it }
                )

                Spacer(Modifier.height(10.dp))

                SettingSwitchRow(
                    title = "Hands-free \"Hey Nova\" Wake",
                    subtitle = "Listen in background for \"Hey Nova\" (uses more battery; may beep on some phones)",
                    checked = wakeWordEnabled,
                    onCheckedChange = { wakeWordEnabled = it }
                )

                Spacer(Modifier.height(10.dp))

                SettingSwitchRow(
                    title = "Screen Vision (Screenshots)",
                    subtitle = "Send screen images to Gemini so it sees icons & WebViews (Android 11+)",
                    checked = useScreenVision,
                    onCheckedChange = { useScreenVision = it }
                )

                Spacer(Modifier.height(10.dp))

                SettingSwitchRow(
                    title = "Speak Step Updates",
                    subtitle = "Read short updates aloud while Nova completes multi-step tasks",
                    checked = speakStepUpdates,
                    onCheckedChange = { speakStepUpdates = it }
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "Max autonomous steps per task: $maxAgentSteps",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Slider(
                    value = maxAgentSteps.toFloat(),
                    onValueChange = { maxAgentSteps = it.roundToInt() },
                    valueRange = 5f..20f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentCyan,
                        activeTrackColor = AccentIndigo
                    )
                )
            }

            Spacer(Modifier.height(16.dp))

            // Personalization
            Text("Your Name (optional)", fontSize = 13.sp, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = userName,
                onValueChange = { userName = it },
                placeholder = { Text("e.g. Rudra", color = TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentIndigo,
                    unfocusedBorderColor = BorderSoft,
                    focusedContainerColor = BgCard,
                    unfocusedContainerColor = BgCard,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(16.dp))

            // Voice settings card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BgCard)
                    .border(1.dp, BorderSoft, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                SettingSwitchRow(
                    title = "Speak replies aloud",
                    subtitle = "Automatically read Nova's answers with voice",
                    checked = autoSpeak,
                    onCheckedChange = { autoSpeak = it }
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Voice speed: ${String.format("%.1f", speechRate)}x",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Slider(
                    value = speechRate,
                    onValueChange = { speechRate = it },
                    valueRange = 0.7f..1.6f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentCyan,
                        activeTrackColor = AccentIndigo
                    )
                )
            }

            Spacer(Modifier.height(16.dp))

            // Gemini AI brain card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BgCard)
                    .border(1.dp, BorderSoft, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = AccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Autonomous AI Brain (Gemini)",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Add a free Gemini API key from aistudio.google.com so Nova can understand ANY app's UI, explain what's on screen, and take multi-step actions automatically in Hindi, Hinglish, or English.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Gemini API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = BorderSoft,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Gemini Model (e.g. gemini-helium)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = BorderSoft,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf("gemini-helium", "gemini-3.5-flash-lite").forEach { preset ->
                        val selected = model.trim().equals(preset, ignoreCase = true)
                        OutlinedButton(
                            onClick = { model = preset },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = preset,
                                fontSize = 11.sp,
                                color = if (selected) AccentCyan else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        onClearChat()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = ErrorCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Chat", color = ErrorCoral)
                }

                Button(
                    onClick = {
                        onSave(
                            AppSettings(
                                geminiApiKey = apiKey,
                                geminiModel = model,
                                autoSpeak = autoSpeak,
                                speechRate = speechRate,
                                userName = userName,
                                overlayEnabled = overlayEnabled,
                                wakeWordEnabled = wakeWordEnabled,
                                useScreenVision = useScreenVision,
                                speakStepUpdates = speakStepUpdates,
                                maxAgentSteps = maxAgentSteps
                            )
                        )
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    enabled: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BgSurface)
            .border(
                1.dp,
                if (enabled) SuccessGreen.copy(alpha = 0.45f) else BorderSoft,
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Icon(
            imageVector = if (enabled) Icons.Rounded.CheckCircle else Icons.Rounded.AccessibilityNew,
            contentDescription = null,
            tint = if (enabled) SuccessGreen else AccentCyan,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 12.5.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
            Text(
                text = if (enabled) "Active" else "Not enabled",
                fontSize = 11.sp,
                color = if (enabled) SuccessGreen else TextSecondary
            )
        }
        if (!enabled) {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(buttonLabel, fontSize = 11.5.sp, color = AccentCyan)
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = TextSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentIndigo
            )
        )
    }
}
