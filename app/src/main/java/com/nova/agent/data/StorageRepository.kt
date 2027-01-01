package com.nova.agent.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class StorageRepository(context: Context) {
    private val store = context.getSharedPreferences("nova_storage", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val savedModel = store.getString("model", "gemini-helium")?.trim().orEmpty()
        val effectiveModel = if (savedModel.isEmpty() ||
            savedModel.equals("gemini-2.5-flash", ignoreCase = true) ||
            savedModel.equals("gemini-2.5-flash-lite", ignoreCase = true)
        ) {
            "gemini-helium"
        } else {
            savedModel
        }
        return AppSettings(
            geminiApiKey = store.getString("api_key", "").orEmpty(),
            geminiModel = effectiveModel,
            autoSpeak = store.getBoolean("auto_speak", true),
            speechRate = store.getFloat("speech_rate", 1.0f),
            userName = store.getString("user_name", "").orEmpty(),
            overlayEnabled = store.getBoolean("overlay_enabled", false),
            wakeWordEnabled = store.getBoolean("wake_word_enabled", false),
            useScreenVision = store.getBoolean("use_screen_vision", true),
            speakStepUpdates = store.getBoolean("speak_step_updates", false),
            maxAgentSteps = store.getInt("max_agent_steps", 12).coerceIn(3, 25)
        )
    }

    fun saveSettings(s: AppSettings) {
        store.edit()
            .putString("api_key", s.geminiApiKey.trim())
            .putString("model", s.geminiModel.trim().ifEmpty { "gemini-helium" })
            .putBoolean("auto_speak", s.autoSpeak)
            .putFloat("speech_rate", s.speechRate.coerceIn(0.6f, 1.8f))
            .putString("user_name", s.userName.trim())
            .putBoolean("overlay_enabled", s.overlayEnabled)
            .putBoolean("wake_word_enabled", s.wakeWordEnabled)
            .putBoolean("use_screen_vision", s.useScreenVision)
            .putBoolean("speak_step_updates", s.speakStepUpdates)
            .putInt("max_agent_steps", s.maxAgentSteps.coerceIn(3, 25))
            .apply()
    }

    fun loadNotes(): List<NoteItem> {
        val text = store.getString("notes", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { idx ->
                val item = arr.getJSONObject(idx)
                NoteItem(
                    id = item.getString("id"),
                    content = item.getString("content"),
                    isDone = item.optBoolean("done", false),
                    createdAt = item.optLong("ts", System.currentTimeMillis())
                )
            }
        }.getOrElse { emptyList() }
    }

    fun saveNotes(notes: List<NoteItem>) {
        val arr = JSONArray()
        for (n in notes) {
            arr.put(
                JSONObject()
                    .put("id", n.id)
                    .put("content", n.content)
                    .put("done", n.isDone)
                    .put("ts", n.createdAt)
            )
        }
        store.edit().putString("notes", arr.toString()).apply()
    }

    fun loadMessages(): List<ChatMessage> {
        val text = store.getString("chat", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { idx ->
                val o = arr.getJSONObject(idx)
                val actArr = o.optJSONArray("acts") ?: JSONArray()
                val badges = (0 until actArr.length()).map { k ->
                    val b = actArr.getJSONObject(k)
                    ActionBadge(b.getString("label"), b.optBoolean("ok", true))
                }
                val sourceName = o.optString("src", "TEXT")
                val src = runCatching { InputSource.valueOf(sourceName) }.getOrDefault(InputSource.TEXT)
                ChatMessage(
                    id = o.getString("id"),
                    sender = if (o.optString("who") == "USER") MessageSender.USER else MessageSender.AGENT,
                    text = o.getString("msg"),
                    timestamp = o.optLong("ts", System.currentTimeMillis()),
                    source = src,
                    actions = badges,
                    usedGemini = o.optBoolean("ai", false)
                )
            }
        }.getOrElse { emptyList() }
    }

    fun saveMessages(messages: List<ChatMessage>) {
        val arr = JSONArray()
        for (m in messages.takeLast(80)) {
            val actArr = JSONArray()
            for (b in m.actions) {
                actArr.put(JSONObject().put("label", b.label).put("ok", b.success))
            }
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("who", m.sender.name)
                    .put("msg", m.text)
                    .put("ts", m.timestamp)
                    .put("src", m.source.name)
                    .put("acts", actArr)
                    .put("ai", m.usedGemini)
            )
        }
        store.edit().putString("chat", arr.toString()).apply()
    }

    fun clearMessages() {
        store.edit().remove("chat").apply()
    }
}
