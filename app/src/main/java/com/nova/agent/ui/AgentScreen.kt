package com.nova.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoteAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.agent.data.ActionBadge
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.InputSource
import com.nova.agent.data.MessageSender
import com.nova.agent.ui.theme.AccentCyan
import com.nova.agent.ui.theme.AccentIndigo
import com.nova.agent.ui.theme.AccentViolet
import com.nova.agent.ui.theme.BgCard
import com.nova.agent.ui.theme.BgElevated
import com.nova.agent.ui.theme.BgMidnight
import com.nova.agent.ui.theme.BgSurface
import com.nova.agent.ui.theme.BorderSoft
import com.nova.agent.ui.theme.ErrorCoral
import com.nova.agent.ui.theme.SuccessGreen
import com.nova.agent.ui.theme.TextPrimary
import com.nova.agent.ui.theme.TextSecondary

@Composable
fun AgentScreen(
    viewModel: AgentViewModel,
    showMicDeniedNotice: Boolean,
    onDismissMicNotice: () -> Unit,
    onMicClick: () -> Unit
) {
    val messages by viewModel.messages.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    val isSpeaking by viewModel.isSpeaking.collectAsState()
    val isThinking by viewModel.isThinking.collectAsState()
    val partialTranscript by viewModel.partialTranscript.collectAsState()
    val rmsLevel by viewModel.rmsLevel.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var showNotesSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val activeNotesCount = notes.count { !it.isDone }

    LaunchedEffect(messages.size, isThinking) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val quickPrompts = listOf(
        "Turn on flashlight",
        "Set a 5 minute timer",
        "Open YouTube",
        "What's my battery?",
        "Add note: Buy milk",
        "Open Wi-Fi settings",
        "Calculate 45 * 12",
        "Tell me a joke"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0D1124), BgMidnight, BgMidnight)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top Header Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(AccentIndigo, AccentCyan))
                    )
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Nova Agent",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val aiConnected = settings.geminiApiKey.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (aiConnected) SuccessGreen else AccentCyan)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (aiConnected) "Gemini AI Mode" else "Built-in Mode",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            // Notes button with count badge
            Box {
                IconButton(onClick = { showNotesSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.NoteAlt,
                        contentDescription = "Notes and tasks",
                        tint = TextPrimary
                    )
                }
                if (activeNotesCount > 0) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(AccentIndigo)
                    ) {
                        Text(
                            text = if (activeNotesCount > 9) "9+" else activeNotesCount.toString(),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            // Auto-speak toggle
            IconButton(
                onClick = {
                    if (isSpeaking) viewModel.stopSpeaking() else viewModel.toggleAutoSpeak()
                }
            ) {
                Icon(
                    imageVector = if (settings.autoSpeak) Icons.AutoMirrored.Rounded.VolumeUp
                    else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = "Toggle voice replies",
                    tint = if (settings.autoSpeak) AccentCyan else TextSecondary
                )
            }

            // Settings button
            IconButton(onClick = { showSettingsSheet = true }) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = TextPrimary
                )
            }
        }

        // Optional status / permission notice banners
        AnimatedVisibility(visible = showMicDeniedNotice) {
            NoticeBanner(
                text = "Microphone permission is needed for voice commands. You can still type anytime!",
                isError = true,
                onDismiss = onDismissMicNotice
            )
        }
        AnimatedVisibility(visible = statusBanner != null) {
            NoticeBanner(
                text = statusBanner.orEmpty(),
                isError = false,
                onDismiss = { viewModel.dismissBanner() }
            )
        }

        // Main Chat / Welcome Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (messages.isEmpty()) {
                WelcomeHero(
                    userName = settings.userName,
                    isListening = isListening,
                    isSpeaking = isSpeaking,
                    rmsLevel = rmsLevel,
                    quickPrompts = quickPrompts,
                    onOrbTap = onMicClick,
                    onPromptClick = { prompt -> viewModel.sendMessage(prompt, InputSource.TEXT) }
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(messages, key = { it.id }) { msg ->
                        MessageBubble(
                            message = msg,
                            onReplayVoice = { viewModel.speakMessage(msg.text) }
                        )
                    }
                    if (isThinking) {
                        item {
                            ThinkingBubble()
                        }
                    }
                }
            }
        }

        // Quick suggestions strip when chat is active
        if (messages.isNotEmpty() && !isListening) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                quickPrompts.forEach { prompt ->
                    QuickChip(text = prompt) {
                        viewModel.sendMessage(prompt, InputSource.TEXT)
                    }
                }
            }
        }

        // Live Listening Banner
        AnimatedVisibility(visible = isListening) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AccentIndigo.copy(alpha = 0.22f))
                    .border(1.dp, AccentIndigo.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = partialTranscript.ifBlank { "Listening... speak your command" },
                    color = TextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { viewModel.stopListening() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "Stop listening",
                        tint = ErrorCoral
                    )
                }
            }
        }

        // Bottom Voice + Text Input Bar
        Surface(
            color = BgSurface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BorderSoft.copy(alpha = 0.6f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                // Mic button with pulse while listening
                val micScale = if (isListening) 1.08f + (rmsLevel * 0.16f) else 1f
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .scale(micScale)
                        .clip(CircleShape)
                        .background(
                            if (isListening) {
                                Brush.linearGradient(listOf(ErrorCoral, Color(0xFFFB7185)))
                            } else {
                                Brush.linearGradient(listOf(AccentIndigo, AccentViolet))
                            }
                        )
                        .clickable { onMicClick() }
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = "Speak command",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Text input box
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "Type or tap mic...",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                viewModel.sendMessage(inputText, InputSource.TEXT)
                                inputText = ""
                                focusManager.clearFocus()
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = BorderSoft,
                        focusedContainerColor = BgCard,
                        unfocusedContainerColor = BgCard,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )

                // Send button
                val canSend = inputText.isNotBlank() && !isThinking
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (canSend) AccentCyan else BgElevated)
                        .clickable(enabled = canSend) {
                            viewModel.sendMessage(inputText, InputSource.TEXT)
                            inputText = ""
                            focusManager.clearFocus()
                        }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = if (canSend) Color(0xFF041A2B) else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (showNotesSheet) {
        NotesSheet(
            notes = notes,
            onAddNote = { viewModel.addNoteManually(it) },
            onToggleDone = { viewModel.toggleNoteDone(it) },
            onDelete = { viewModel.deleteNoteById(it) },
            onDismiss = { showNotesSheet = false }
        )
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settings = settings,
            onSave = { viewModel.saveSettings(it) },
            onClearChat = { viewModel.clearChat() },
            onDismiss = { showSettingsSheet = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeHero(
    userName: String,
    isListening: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    quickPrompts: List<String>,
    onOrbTap: () -> Unit,
    onPromptClick: (String) -> Unit
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val orbScale = when {
        isListening -> 1.05f + rmsLevel * 0.2f
        isSpeaking -> pulse * 1.06f
        else -> pulse
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
    ) {
        // Outer glow ring
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(144.dp)
                .scale(orbScale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            AccentIndigo.copy(alpha = 0.42f),
                            AccentCyan.copy(alpha = 0.16f),
                            Color.Transparent
                        )
                    )
                )
                .clickable { onOrbTap() }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(92.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (isListening) listOf(ErrorCoral, AccentViolet)
                            else listOf(AccentIndigo, AccentCyan)
                        )
                    )
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                    contentDescription = "Tap to speak",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = if (userName.isNotBlank()) "Hi $userName, I'm Nova" else "Hi, I'm Nova",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = if (isListening) "I'm listening... go ahead!"
            else "Tap the orb to speak, or type below.\nI can run actions right on your phone.",
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            color = TextSecondary
        )

        Spacer(Modifier.height(26.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            quickPrompts.forEach { prompt ->
                QuickChip(text = prompt) { onPromptClick(prompt) }
            }
        }
    }
}

@Composable
private fun QuickChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(BgCard)
            .border(1.dp, BorderSoft, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = TextPrimary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    onReplayVoice: () -> Unit
) {
    val isUser = message.sender == MessageSender.USER
    Row(
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(
                        RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (isUser) 18.dp else 6.dp,
                            bottomEnd = if (isUser) 6.dp else 18.dp
                        )
                    )
                    .background(
                        if (isUser) Brush.linearGradient(listOf(AccentIndigo, Color(0xFF4F46E5)))
                        else Brush.linearGradient(listOf(BgCard, BgElevated))
                    )
                    .border(
                        width = if (isUser) 0.dp else 1.dp,
                        color = if (isUser) Color.Transparent else BorderSoft,
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (isUser) 18.dp else 6.dp,
                            bottomEnd = if (isUser) 6.dp else 18.dp
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Column {
                    if (isUser && message.source == InputSource.VOICE) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Voice",
                                fontSize = 10.sp,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }
                    }

                    Text(
                        text = message.text,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        color = if (isUser) Color.White else TextPrimary
                    )

                    if (!isUser && message.actions.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            message.actions.forEach { badge ->
                                ActionBadgeChip(badge)
                            }
                        }
                    }
                }
            }

            if (!isUser) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 4.dp, start = 4.dp)
                        .clickable { onReplayVoice() }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Read aloud",
                        tint = TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (message.usedGemini) "Listen · Gemini AI" else "Listen",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionBadgeChip(badge: ActionBadge) {
    val tint = if (badge.success) SuccessGreen else ErrorCoral
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = if (badge.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = badge.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

@Composable
private fun ThinkingBubble() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(BgCard)
            .border(1.dp, BorderSoft, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = AccentCyan,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text("Thinking...", fontSize = 13.sp, color = TextSecondary)
    }
}

@Composable
private fun NoticeBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val color = if (isError) ErrorCoral else AccentCyan
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss",
                tint = TextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
