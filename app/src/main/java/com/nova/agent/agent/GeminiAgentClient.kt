package com.nova.agent.agent

import com.nova.agent.data.ActionBadge
import com.nova.agent.data.AgentResponse
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.MessageSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiAgentClient(private val executor: ActionExecutor) {

    suspend fun chat(
        apiKey: String,
        model: String,
        userName: String,
        history: List<ChatMessage>,
        latestUserText: String
    ): AgentResponse = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=${apiKey.trim()}"

        val contents = JSONArray()
        // Include recent conversation context
        history.takeLast(12).forEach { msg ->
            val role = if (msg.sender == MessageSender.USER) "user" else "model"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", latestUserText)))
        )

        val collectedBadges = mutableListOf<ActionBadge>()
        val nameInstruction = if (userName.isNotBlank()) "The user's name is $userName. " else ""
        val systemPrompt = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put(
                    "text",
                    "You are Nova, a helpful, concise, friendly Android AI agent. ${nameInstruction}" +
                        "You can both talk with the user AND perform real actions on their Android phone using the provided tools. " +
                        "When the user asks to do something on the device (open an app, toggle flashlight, set alarm/timer, save/read notes, adjust volume, search YouTube/Google, dial a number, open settings, check battery/time, calculate math), always call the appropriate tool. " +
                        "Keep replies short, warm, and natural so they sound great when read aloud by text-to-speech."
                )
            )
        )

        val tools = JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations()))

        // Up to 3 tool-calling rounds
        repeat(3) {
            val payload = JSONObject()
                .put("systemInstruction", systemPrompt)
                .put("contents", contents)
                .put("tools", tools)

            val responseJson = postJson(url, payload)
            val candidates = responseJson.optJSONArray("candidates")
                ?: throw IllegalStateException("Empty response from Gemini.")
            val candidate = candidates.getJSONObject(0)
            val modelContent = candidate.getJSONObject("content")
            val parts = modelContent.optJSONArray("parts") ?: JSONArray()

            // Collect any function calls requested by the model
            val functionCalls = mutableListOf<JSONObject>()
            val textBuilder = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                if (part.has("functionCall")) {
                    functionCalls.add(part.getJSONObject("functionCall"))
                } else if (part.has("text")) {
                    textBuilder.append(part.getString("text"))
                }
            }

            if (functionCalls.isEmpty()) {
                val finalReply = textBuilder.toString().trim()
                    .ifBlank { "Done!" }
                return@withContext AgentResponse(
                    reply = finalReply,
                    actions = collectedBadges,
                    usedGemini = true
                )
            }

            // Append model turn containing function calls
            contents.put(modelContent)

            // Execute each requested tool and send functionResponse back
            val responseParts = JSONArray()
            for (call in functionCalls) {
                val fnName = call.getString("name")
                val fnArgs = call.optJSONObject("args") ?: JSONObject()
                val execResult = executor.execute(fnName, fnArgs)
                collectedBadges.add(ActionBadge(execResult.badgeLabel, execResult.success))

                responseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", fnName)
                            .put(
                                "response",
                                JSONObject()
                                    .put("success", execResult.success)
                                    .put("result", execResult.summary)
                            )
                    )
                )
            }

            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", responseParts)
            )
        }

        AgentResponse(
            reply = "I finished running your actions!",
            actions = collectedBadges,
            usedGemini = true
        )
    }

    private fun postJson(urlString: String, body: JSONObject): JSONObject {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 25000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }

            if (code !in 200..299) {
                val msg = runCatching {
                    JSONObject(text).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().ifBlank { "HTTP $code" }
                throw IllegalStateException(msg)
            }

            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun buildToolDeclarations(): JSONArray = JSONArray().apply {
        put(
            tool(
                name = "open_app",
                description = "Open an installed Android app by name (e.g., YouTube, WhatsApp, Camera, Chrome, Maps, Settings, Calculator, Clock, Spotify).",
                properties = JSONObject().put(
                    "app_name",
                    prop("STRING", "Name of the app to launch")
                ),
                required = listOf("app_name")
            )
        )
        put(
            tool(
                name = "open_website",
                description = "Open a website URL or run a Google search in the browser.",
                properties = JSONObject().put(
                    "url_or_query",
                    prop("STRING", "URL like wikipedia.org or search query")
                ),
                required = listOf("url_or_query")
            )
        )
        put(
            tool(
                name = "search_youtube",
                description = "Search for videos or music on YouTube.",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Search query for YouTube")
                ),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "toggle_flashlight",
                description = "Turn the device camera flashlight/torch on or off.",
                properties = JSONObject().put(
                    "enabled",
                    prop("BOOLEAN", "True to turn ON, false to turn OFF")
                ),
                required = listOf("enabled")
            )
        )
        put(
            tool(
                name = "set_alarm",
                description = "Set an alarm using the Clock app (24-hour format).",
                properties = JSONObject()
                    .put("hour", prop("INTEGER", "Hour 0-23"))
                    .put("minute", prop("INTEGER", "Minute 0-59"))
                    .put("label", prop("STRING", "Short alarm label")),
                required = listOf("hour", "minute")
            )
        )
        put(
            tool(
                name = "set_timer",
                description = "Start a countdown timer in the Clock app.",
                properties = JSONObject()
                    .put("seconds", prop("INTEGER", "Duration in seconds"))
                    .put("label", prop("STRING", "Short timer label")),
                required = listOf("seconds")
            )
        )
        put(
            tool(
                name = "dial_number",
                description = "Open the Phone dialer with a phone number ready to call.",
                properties = JSONObject().put(
                    "phone_number",
                    prop("STRING", "Phone number digits")
                ),
                required = listOf("phone_number")
            )
        )
        put(
            tool(
                name = "send_sms",
                description = "Open the SMS messaging app with an optional number and prefilled message.",
                properties = JSONObject()
                    .put("phone_number", prop("STRING", "Recipient phone number (optional)"))
                    .put("message", prop("STRING", "Message text")),
                required = listOf("message")
            )
        )
        put(
            tool(
                name = "send_whatsapp",
                description = "Open WhatsApp with a prefilled message.",
                properties = JSONObject()
                    .put("phone_number", prop("STRING", "Phone number with country code if provided"))
                    .put("message", prop("STRING", "Message text")),
                required = listOf("message")
            )
        )
        put(
            tool(
                name = "adjust_volume",
                description = "Adjust media volume on the phone.",
                properties = JSONObject()
                    .put("mode", prop("STRING", "One of: up, down, mute, max, set"))
                    .put("percent", prop("INTEGER", "Target volume 0-100 when mode is set")),
                required = listOf("mode")
            )
        )
        put(
            tool(
                name = "open_settings",
                description = "Open a specific Android settings screen.",
                properties = JSONObject().put(
                    "section",
                    prop("STRING", "One of: main, wifi, bluetooth, display, sound, battery, airplane, apps, location")
                ),
                required = listOf("section")
            )
        )
        put(
            tool(
                name = "add_note",
                description = "Save a new note, task, or reminder inside Nova Agent.",
                properties = JSONObject().put(
                    "content",
                    prop("STRING", "Text of the note or task")
                ),
                required = listOf("content")
            )
        )
        put(
            tool(
                name = "list_notes",
                description = "List all saved notes and tasks.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "complete_note",
                description = "Mark a saved note/task as completed.",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Words matching the note to mark done")
                ),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "delete_note",
                description = "Delete a saved note/task.",
                properties = JSONObject().put(
                    "query",
                    prop("STRING", "Words matching the note to delete")
                ),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "add_calendar_event",
                description = "Open the Calendar app to create a new event.",
                properties = JSONObject()
                    .put("title", prop("STRING", "Event title"))
                    .put("description", prop("STRING", "Optional details")),
                required = listOf("title")
            )
        )
        put(
            tool(
                name = "get_device_status",
                description = "Get current battery level, charging state, date, and time.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "calculate_math",
                description = "Evaluate a basic math expression accurately.",
                properties = JSONObject().put(
                    "expression",
                    prop("STRING", "Math expression like 25 * 4 + 10")
                ),
                required = listOf("expression")
            )
        )
    }

    private fun tool(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject {
        val params = JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            params.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", params)
    }

    private fun prop(type: String, description: String): JSONObject =
        JSONObject()
            .put("type", type)
            .put("description", description)
}
