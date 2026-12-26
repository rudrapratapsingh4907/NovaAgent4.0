package com.nova.agent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nova.agent.agent.ActionExecutor
import com.nova.agent.agent.GeminiAgentClient
import com.nova.agent.agent.LocalAgentBrain
import com.nova.agent.data.AppSettings
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.InputSource
import com.nova.agent.data.MessageSender
import com.nova.agent.data.NoteItem
import com.nova.agent.data.StorageRepository
import com.nova.agent.voice.VoiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = StorageRepository(application)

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

    private val actionExecutor = ActionExecutor(
        context = application,
        onNotesChanged = { updated ->
            _notes.value = updated
            storage.saveNotes(updated)
        },
        getNotes = { _notes.value }
    )

    private val localBrain = LocalAgentBrain(actionExecutor)
    private val geminiClient = GeminiAgentClient(actionExecutor)

    private val voiceManager = VoiceManager(
        context = application,
        onTranscriptReady = { transcript ->
            sendMessage(transcript, InputSource.VOICE)
        },
        onVoiceError = { errorMsg ->
            _statusBanner.value = errorMsg
        }
    )

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel

    init {
        voiceManager.setSpeechRate(_settings.value.speechRate)
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun toggleListening() {
        if (voiceManager.isListening.value) {
            voiceManager.stopListening()
        } else {
            _statusBanner.value = null
            voiceManager.startListening()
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
        if (!updated.autoSpeak) {
            voiceManager.stopSpeaking()
        }
    }

    fun saveSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        storage.saveSettings(newSettings)
        voiceManager.setSpeechRate(newSettings.speechRate)
    }

    fun speakMessage(text: String) {
        voiceManager.speak(text)
    }

    fun sendMessage(rawText: String, source: InputSource = InputSource.TEXT) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || _isThinking.value) return

        voiceManager.stopSpeaking()
        _statusBanner.value = null

        val userMsg = ChatMessage(
            sender = MessageSender.USER,
            text = trimmed,
            source = source
        )
        val historyBefore = _messages.value
        appendMessage(userMsg)
        _isThinking.value = true

        viewModelScope.launch {
            val currentSettings = _settings.value
            val response = if (currentSettings.geminiApiKey.isNotBlank()) {
                runCatching {
                    geminiClient.chat(
                        apiKey = currentSettings.geminiApiKey,
                        model = currentSettings.geminiModel,
                        userName = currentSettings.userName,
                        history = historyBefore,
                        latestUserText = trimmed
                    )
                }.getOrElse { error ->
                    val fallback = localBrain.process(trimmed, currentSettings.userName)
                    val note = if (fallback.actions.isNotEmpty()) {
                        fallback.reply
                    } else {
                        "Gemini connection issue (${error.localizedMessage ?: "error"}). Running in built-in mode instead:\n\n${fallback.reply}"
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

            if (currentSettings.autoSpeak) {
                voiceManager.speak(response.reply)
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

    override fun onCleared() {
        voiceManager.release()
        super.onCleared()
    }
}
