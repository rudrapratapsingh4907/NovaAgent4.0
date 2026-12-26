package com.nova.agent.data

import java.util.UUID

enum class MessageSender {
    USER,
    AGENT
}

enum class InputSource {
    TEXT,
    VOICE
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
    val userName: String = ""
)

data class ActionExecutionResult(
    val success: Boolean,
    val badgeLabel: String,
    val summary: String
)

data class AgentResponse(
    val reply: String,
    val actions: List<ActionBadge> = emptyList(),
    val usedGemini: Boolean = false
)
