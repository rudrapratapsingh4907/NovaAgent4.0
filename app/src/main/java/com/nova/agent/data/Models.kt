package com.nova.agent.data

import java.util.UUID

enum class MessageSender {
    USER,
    AGENT
}

enum class InputSource {
    TEXT,
    VOICE,
    OVERLAY,
    WAKE
}

data class ActionBadge(
    val label: String,
    val success: Boolean = true
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: MessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val source: InputSource = InputSource.TEXT,
    val actions: List<ActionBadge> = emptyList(),
    val usedGemini: Boolean = false
)

data class NoteItem(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class AppSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val autoSpeak: Boolean = true,
    val speechRate: Float = 1.0f,
    val userName: String = "",
    val overlayEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val useScreenVision: Boolean = true,
    val speakStepUpdates: Boolean = false,
    val maxAgentSteps: Int = 12
)

data class ActionExecutionResult(
    val success: Boolean,
    val badgeLabel: String,
    val summary: String,
    val waitAfterMs: Long = 0L
)

data class AgentResponse(
    val reply: String,
    val actions: List<ActionBadge> = emptyList(),
    val usedGemini: Boolean = false
)

data class ScreenElement(
    val id: Int,
    val text: String,
    val contentDesc: String,
    val resourceId: String,
    val className: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    val isFocused: Boolean
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    val displayLabel: String
        get() = text.ifBlank { contentDesc }.ifBlank {
            resourceId.substringAfterLast('/').replace('_', ' ')
        }
}

data class ScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val elements: List<ScreenElement>,
    val compactDescription: String,
    val screenshotBase64: String? = null,
    val capturedAt: Long = System.currentTimeMillis()
)

enum class AgentPhase {
    IDLE,
    WAKE_LISTENING,
    LISTENING,
    THINKING,
    EXECUTING,
    AWAITING_CONFIRMATION,
    SPEAKING
}

data class PendingConfirmation(
    val prompt: String,
    val riskSummary: String
)

data class LiveAgentState(
    val phase: AgentPhase = AgentPhase.IDLE,
    val headline: String = "Ready",
    val detail: String = "",
    val activeGoal: String = "",
    val currentStep: Int = 0,
    val maxSteps: Int = 12,
    val activePackage: String = "",
    val stepLogs: List<String> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null
)
