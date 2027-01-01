package com.nova.agent.agent

import android.content.Context
import com.nova.agent.accessibility.NovaAccessibilityService
import com.nova.agent.data.AgentPhase
import com.nova.agent.data.AppSettings
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.InputSource
import com.nova.agent.data.LiveAgentState
import com.nova.agent.data.MessageSender
import com.nova.agent.data.NoteItem
import com.nova.agent.data.PendingConfirmation
import com.nova.agent.data.StorageRepository
import com.nova.agent.voice.VoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AgentController(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storage = StorageRepository(appContext)

    private val _settings = MutableStateFlow(storage.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _notes = MutableStateFlow(storage.loadNotes())
    val notes: StateFlow<List<NoteItem>> = _notes.asStateFlow()

    private val _messages = MutableStateFlow(storage.loadMessages())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _liveState = MutableStateFlow(LiveAgentState())
    val liveState: StateFlow<LiveAgentState> = _liveState.asStateFlow()

    private var activeTaskJob: Job? = null
    private var confirmationDeferred: CompletableDeferred<Boolean>? = null

    private val actionExecutor = ActionExecutor(
        context = appContext,
        onNotesChanged = { updated ->
            _notes.value = updated
            storage.saveNotes(updated)
        },
        getNotes = { _notes.value }
    )

    private val localBrain = LocalAgentBrain(actionExecutor)
    private val geminiClient = GeminiAgentClient(actionExecutor)

    val voiceManager = VoiceManager(
        context = appContext,
        onTranscriptReady = { transcript, source ->
            sendMessage(transcript, source)
        },
        onVoiceError = { errorMsg ->
            _statusBanner.value = errorMsg
            if (!_isThinking.value) {
                _liveState.update {
                    it.copy(
                        phase = if (_settings.value.wakeWordEnabled) AgentPhase.WAKE_LISTENING else AgentPhase.IDLE,
                        headline = "Voice notice",
                        detail = errorMsg
                    )
                }
            }
        },
        onWakePhraseOnly = {
            _liveState.update {
                it.copy(phase = AgentPhase.LISTENING, headline = "Listening…", detail = "Haan, boliye?")
            }
        }
    )

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val isWakeListening: StateFlow<Boolean> = voiceManager.isWakeListening
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel
    val isAccessibilityEnabled: StateFlow<Boolean> = NovaAccessibilityService.isConnected

    init {
        voiceManager.setSpeechRate(_settings.value.speechRate)
        scope.launch {
            voiceManager.isListening.collect { listening ->
                if (listening) {
                    _liveState.update {
                        it.copy(
                            phase = AgentPhase.LISTENING,
                            headline = "Listening…",
                            detail = voiceManager.partialTranscript.value.ifBlank { "Speak your command…" }
                        )
                    }
                } else if (!_isThinking.value && !voiceManager.isSpeaking.value &&
                    _liveState.value.phase == AgentPhase.LISTENING
                ) {
                    _liveState.update {
                        it.copy(
                            phase = if (_settings.value.wakeWordEnabled) AgentPhase.WAKE_LISTENING else AgentPhase.IDLE,
                            headline = if (_settings.value.wakeWordEnabled) "Say \"Hey Nova\"" else "Ready",
                            detail = ""
                        )
                    }
                }
            }
        }
        scope.launch {
            voiceManager.partialTranscript.collect { partial ->
                if (voiceManager.isListening.value && partial.isNotBlank()) {
                    _liveState.update { it.copy(detail = partial) }
                }
            }
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun toggleListening(source: InputSource = InputSource.VOICE) {
        if (voiceManager.isListening.value) {
            voiceManager.stopListening()
        } else {
            _statusBanner.value = null
            voiceManager.startListening(source)
        }
    }

    fun stopListening() {
        voiceManager.stopListening()
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    fun toggleAutoSpeak() {
        val updated = _settings.value.copy(autoSpeak = !_settings.value.autoSpeak)
        saveSettings(updated)
        if (!updated.autoSpeak) voiceManager.stopSpeaking()
    }

    fun saveSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        storage.saveSettings(newSettings)
        voiceManager.setSpeechRate(newSettings.speechRate)
        voiceManager.setWakeWordEnabled(newSettings.wakeWordEnabled)
        if (!_isThinking.value && !voiceManager.isListening.value) {
            _liveState.update {
                it.copy(
                    phase = if (newSettings.wakeWordEnabled) AgentPhase.WAKE_LISTENING else AgentPhase.IDLE,
                    headline = if (newSettings.wakeWordEnabled) "Say \"Hey Nova\"" else "Ready"
                )
            }
        }
    }

    fun syncWakeWordService(enabled: Boolean) {
        voiceManager.setWakeWordEnabled(enabled)
    }

    fun speakMessage(text: String) {
        voiceManager.speak(text)
    }

    fun respondToConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
        confirmationDeferred = null
        _liveState.update {
            it.copy(
                phase = AgentPhase.EXECUTING,
                headline = if (approved) "Approved, continuing…" else "Cancelling…",
                pendingConfirmation = null
            )
        }
    }

    fun cancelActiveTask() {
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        activeTaskJob?.cancel()
        activeTaskJob = null
        voiceManager.stopSpeaking()
        voiceManager.setWakePausedForTask(false)
        _isThinking.value = false
        _liveState.update {
            it.copy(
                phase = if (_settings.value.wakeWordEnabled) AgentPhase.WAKE_LISTENING else AgentPhase.IDLE,
                headline = "Stopped",
                detail = "Task cancelled.",
                pendingConfirmation = null
            )
        }
    }

    fun sendMessage(rawText: String, source: InputSource = InputSource.TEXT) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        if (_isThinking.value) {
            // Allow interrupting a running task with "stop" / "cancel" / "ruko"
            val low = trimmed.lowercase()
            if (low in listOf("stop", "cancel", "ruko", "band karo", "abort")) {
                cancelActiveTask()
            }
            return
        }

        voiceManager.stopSpeaking()
        voiceManager.setWakePausedForTask(true)
        _statusBanner.value = null

        val userMsg = ChatMessage(
            sender = MessageSender.USER,
            text = trimmed,
            source = source
        )
        val historyBefore = _messages.value
        appendMessage(userMsg)
        _isThinking.value = true

        val currentSettings = _settings.value
        _liveState.value = LiveAgentState(
            phase = AgentPhase.THINKING,
            headline = "Thinking…",
            detail = trimmed.take(60),
            activeGoal = trimmed,
            currentStep = 0,
            maxSteps = currentSettings.maxAgentSteps,
            activePackage = NovaAccessibilityService.currentPackage.value,
            stepLogs = emptyList()
        )

        activeTaskJob = scope.launch {
            try {
                val response = if (currentSettings.geminiApiKey.isNotBlank()) {
                    runCatching {
                        geminiClient.runTask(
                            apiKey = currentSettings.geminiApiKey,
                            model = currentSettings.geminiModel,
                            userName = currentSettings.userName,
                            history = historyBefore,
                            latestUserText = trimmed,
                            maxSteps = currentSettings.maxAgentSteps,
                            useScreenVision = currentSettings.useScreenVision,
                            callbacks = AgentStepCallbacks(
                                onStepUpdate = { step, maxSteps, label, activePkg ->
                                    _liveState.update { state ->
                                        val updatedLogs = if (state.stepLogs.lastOrNull() != label) {
                                            (state.stepLogs + "Step $step: $label").takeLast(8)
                                        } else {
                                            state.stepLogs
                                        }
                                        state.copy(
                                            phase = AgentPhase.EXECUTING,
                                            headline = "Step $step/$maxSteps",
                                            detail = label,
                                            currentStep = step,
                                            maxSteps = maxSteps,
                                            activePackage = activePkg,
                                            stepLogs = updatedLogs
                                        )
                                    }
                                    if (currentSettings.speakStepUpdates && step > 1 &&
                                        !label.startsWith("Reading ") &&
                                        !label.startsWith("Checking ") &&
                                        !label.startsWith("Thinking")
                                    ) {
                                        voiceManager.speak(label, queue = false)
                                    }
                                },
                                onSpeakProgress = { msg ->
                                    _liveState.update { it.copy(detail = msg) }
                                    voiceManager.speak(msg, queue = false)
                                },
                                onAskConfirmation = { prompt, riskSummary ->
                                    val deferred = CompletableDeferred<Boolean>()
                                    confirmationDeferred = deferred
                                    _liveState.update {
                                        it.copy(
                                            phase = AgentPhase.AWAITING_CONFIRMATION,
                                            headline = "Confirm action?",
                                            detail = prompt,
                                            pendingConfirmation = PendingConfirmation(prompt, riskSummary)
                                        )
                                    }
                                    voiceManager.speak(prompt, queue = false)
                                    deferred.await()
                                }
                            )
                        )
                    }.getOrElse { error ->
                        if (error is CancellationException) throw error
                        val fallback = localBrain.process(trimmed, currentSettings.userName)
                        val note = if (fallback.actions.isNotEmpty()) {
                            fallback.reply
                        } else {
                            "Gemini connection issue (${error.localizedMessage ?: "error"}). Built-in mode:\n\n${fallback.reply}"
                        }
                        fallback.copy(reply = note, usedGemini = false)
                    }
                } else {
                    localBrain.process(trimmed, currentSettings.userName)
                }

                val agentMsg = ChatMessage(
                    sender = MessageSender.AGENT,
                    text = response.reply,
                    actions = response.actions,
                    usedGemini = response.usedGemini
                )
                appendMessage(agentMsg)
                _isThinking.value = false

                _liveState.update {
                    it.copy(
                        phase = if (currentSettings.autoSpeak) AgentPhase.SPEAKING else AgentPhase.IDLE,
                        headline = "Done",
                        detail = response.reply.take(120),
                        pendingConfirmation = null
                    )
                }

                if (currentSettings.autoSpeak) {
                    voiceManager.speak(response.reply) {
                        voiceManager.setWakePausedForTask(false)
                        _liveState.update { s ->
                            s.copy(
                                phase = if (_settings.value.wakeWordEnabled) AgentPhase.WAKE_LISTENING else AgentPhase.IDLE,
                                headline = if (_settings.value.wakeWordEnabled) "Say \"Hey Nova\"" else "Ready"
                            )
                        }
                    }
                } else {
                    voiceManager.setWakePausedForTask(false)
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                confirmationDeferred = null
                activeTaskJob = null
                _isThinking.value = false
                if (!voiceManager.isSpeaking.value) {
                    voiceManager.setWakePausedForTask(false)
                }
            }
        }
    }

    fun addNoteManually(content: String) {
        val clean = content.trim()
        if (clean.isEmpty()) return
        val updated = listOf(NoteItem(content = clean)) + _notes.value
        _notes.value = updated
        storage.saveNotes(updated)
    }

    fun toggleNoteDone(id: String) {
        val updated = _notes.value.map {
            if (it.id == id) it.copy(isDone = !it.isDone) else it
        }
        _notes.value = updated
        storage.saveNotes(updated)
    }

    fun deleteNoteById(id: String) {
        val updated = _notes.value.filterNot { it.id == id }
        _notes.value = updated
        storage.saveNotes(updated)
    }

    fun clearChat() {
        voiceManager.stopSpeaking()
        _messages.value = emptyList()
        storage.clearMessages()
    }

    private fun appendMessage(message: ChatMessage) {
        val updated = _messages.value + message
        _messages.value = updated
        storage.saveMessages(updated)
    }
}
