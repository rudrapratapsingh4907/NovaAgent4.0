package com.nova.agent.ui

import android.app.Application
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import com.nova.agent.NovaApplication
import com.nova.agent.data.AppSettings
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.InputSource
import com.nova.agent.data.LiveAgentState
import com.nova.agent.data.NoteItem
import com.nova.agent.service.NovaOverlayService
import kotlinx.coroutines.flow.StateFlow

class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = (application as NovaApplication).controller

    val settings: StateFlow<AppSettings> = controller.settings
    val notes: StateFlow<List<NoteItem>> = controller.notes
    val messages: StateFlow<List<ChatMessage>> = controller.messages
    val isThinking: StateFlow<Boolean> = controller.isThinking
    val statusBanner: StateFlow<String?> = controller.statusBanner
    val liveState: StateFlow<LiveAgentState> = controller.liveState

    val isListening: StateFlow<Boolean> = controller.isListening
    val isWakeListening: StateFlow<Boolean> = controller.isWakeListening
    val partialTranscript: StateFlow<String> = controller.partialTranscript
    val isSpeaking: StateFlow<Boolean> = controller.isSpeaking
    val rmsLevel: StateFlow<Float> = controller.rmsLevel
    val isAccessibilityEnabled: StateFlow<Boolean> = controller.isAccessibilityEnabled
    val isOverlayServiceRunning: StateFlow<Boolean> = NovaOverlayService.isRunning

    fun dismissBanner() = controller.dismissBanner()

    fun toggleListening() = controller.toggleListening(InputSource.VOICE)

    fun stopListening() = controller.stopListening()

    fun stopSpeaking() = controller.stopSpeaking()

    fun cancelActiveTask() = controller.cancelActiveTask()

    fun respondToConfirmation(approved: Boolean) = controller.respondToConfirmation(approved)

    fun toggleAutoSpeak() = controller.toggleAutoSpeak()

    fun saveSettings(newSettings: AppSettings) {
        controller.saveSettings(newSettings)
        val app = getApplication<Application>()
        if (newSettings.overlayEnabled || newSettings.wakeWordEnabled) {
            NovaOverlayService.start(app, NovaOverlayService.ACTION_REFRESH_OVERLAY)
        } else {
            NovaOverlayService.stop(app)
        }
    }

    fun toggleOverlayQuick(): Boolean {
        val app = getApplication<Application>()
        if (!Settings.canDrawOverlays(app)) {
            return false
        }
        val cur = settings.value
        val next = cur.copy(overlayEnabled = !cur.overlayEnabled)
        saveSettings(next)
        return true
    }

    fun speakMessage(text: String) = controller.speakMessage(text)

    fun sendMessage(rawText: String, source: InputSource = InputSource.TEXT) =
        controller.sendMessage(rawText, source)

    fun addNoteManually(content: String) = controller.addNoteManually(content)

    fun toggleNoteDone(id: String) = controller.toggleNoteDone(id)

    fun deleteNoteById(id: String) = controller.deleteNoteById(id)

    fun clearChat() = controller.clearChat()
}
