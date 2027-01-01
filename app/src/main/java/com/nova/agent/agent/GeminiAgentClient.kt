package com.nova.agent.agent

import com.nova.agent.accessibility.NovaAccessibilityService
import com.nova.agent.data.ActionBadge
import com.nova.agent.data.AgentResponse
import com.nova.agent.data.ChatMessage
import com.nova.agent.data.MessageSender
import com.nova.agent.data.ScreenSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AgentStepCallbacks(
    val onStepUpdate: (step: Int, maxSteps: Int, label: String, activePackage: String) -> Unit = { _, _, _, _ -> },
    val onSpeakProgress: (String) -> Unit = {},
    val onAskConfirmation: suspend (prompt: String, riskSummary: String) -> Boolean = { _, _ -> false }
)

class GeminiAgentClient(private val executor: ActionExecutor) {

    suspend fun runTask(
        apiKey: String,
        model: String,
        userName: String,
        history: List<ChatMessage>,
        latestUserText: String,
        maxSteps: Int = 12,
        useScreenVision: Boolean = true,
        callbacks: AgentStepCallbacks = AgentStepCallbacks()
    ): AgentResponse = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=${apiKey.trim()}"
        val accessibilityService = NovaAccessibilityService.getInstance()
        val hasScreenControl = accessibilityService != null
        val stepLimit = maxSteps.coerceIn(3, 25)

        val contents = JSONArray()
        // Include compact recent conversation history with strict user/model alternation
        var lastRole = ""
        history.takeLast(8).forEach { msg ->
            val role = if (msg.sender == MessageSender.USER) "user" else "model"
            if (msg.text.isBlank()) return@forEach
            if (role == lastRole && contents.length() > 0) {
                val prev = contents.getJSONObject(contents.length() - 1)
                prev.getJSONArray("parts").put(JSONObject().put("text", msg.text))
            } else {
                contents.put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                )
                lastRole = role
            }
        }
        // Gemini requires contents to start with user if non-empty
        if (contents.length() > 0 && contents.getJSONObject(0).optString("role") != "user") {
            contents.remove(0)
        }

        // Initial snapshot of whatever is currently on screen
        val initialSnapshot = if (hasScreenControl) {
            accessibilityService?.captureSnapshot(includeScreenshot = useScreenVision)
        } else {
            null
        }

        val userParts = JSONArray().put(JSONObject().put("text", latestUserText))
        if (initialSnapshot != null) {
            userParts.put(
                JSONObject().put(
                    "text",
                    "\n[CURRENT SCREEN]\n${initialSnapshot.compactDescription}"
                )
            )
            appendScreenshotPart(userParts, initialSnapshot)
        }
        if (lastRole == "user" && contents.length() > 0) {
            contents.getJSONObject(contents.length() - 1).getJSONArray("parts").let { prevParts ->
                for (i in 0 until userParts.length()) prevParts.put(userParts.get(i))
            }
        } else {
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", userParts)
            )
        }

        val collectedBadges = mutableListOf<ActionBadge>()
        val nameInstruction = if (userName.isNotBlank()) "The user's name is $userName. " else ""
        val screenModeHint = if (hasScreenControl) {
            "Screen Control (AccessibilityService) is ENABLED. You can SEE the current app UI tree (and screenshot when available) and ACT inside ANY app using click_element, click_text, type_text, press_enter, tap_coordinates, scroll_screen, swipe_screen, press_back, press_home, open_recents, open_notifications, and wait_seconds."
        } else {
            "Screen Control (AccessibilityService) is currently DISABLED. You can still launch apps, use device tools, and answer questions. If the user asks you to read or click inside another app, politely tell them to enable 'Nova Agent Screen Control' in Settings → Accessibility."
        }

        val systemPrompt = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put(
                    "text",
                    """
                    You are Nova, an autonomous Android AI agent. $nameInstruction
                    $screenModeHint

                    CRITICAL AUTONOMOUS RULES:
                    1. Language: ALWAYS reply in the exact same language/style the user uses (Hindi, Hinglish, or English). Keep spoken replies short, clear, and natural.
                    2. Never stop early! If the user asks you to do something inside an app (e.g., "YouTube kholo aur Arijit Singh ka song chalao", "WhatsApp pe mom ko hi bhejo", "Chrome me weather search karke batao", "settings me dark mode on karo"), DO NOT stop after open_app. Keep reading the updated screen and executing steps (tap search, type query, press enter/search, click result, scroll, read info, etc.) until the task is genuinely complete!
                    3. Always use the LATEST [CURRENT SCREEN] element IDs ([1], [2], ...) when calling click_element, long_press_element, or type_text. If a button is only visible as an icon in the screenshot (no text/id), use tap_coordinates with the exact x, y pixel coordinates scaled to the reported screen width x height.
                    4. Ignore Nova's own tiny floating orb bubble if visible in the screenshot.
                    5. Explain what you see! If the user asks what's on the screen or wants status, read the screen carefully and summarize it clearly.
                    6. Use speak_progress for very brief status updates when starting a multi-step flow or explaining an intermediate finding (don't spam it on every single tap).
                    7. Safety FIRST: Before confirming a real financial payment, transferring money, buying/placing an order, deleting important data/accounts, or uninstalling an app, ALWAYS call ask_confirmation so the user can approve with Yes/No.
                    8. When finished, reply concisely without calling more tools.
                    """.trimIndent()
                )
            )
        )

        val tools = JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations()))

        for (step in 1..stepLimit) {
            currentCoroutineContext().ensureActive()

            callbacks.onStepUpdate(
                step,
                stepLimit,
                if (step == 1) "Thinking…" else "Checking screen (step $step/$stepLimit)…",
                initialSnapshot?.packageName.orEmpty()
            )

            // Strip screenshots from older turns to keep requests fast and light
            stripOldInlineData(contents)

            val payload = JSONObject()
                .put("systemInstruction", systemPrompt)
                .put("contents", contents)
                .put("tools", tools)

            val responseJson = postJson(url, payload)
            val candidates = responseJson.optJSONArray("candidates")
                ?: throw IllegalStateException("Empty response from Gemini.")
            val candidate = candidates.getJSONObject(0)
            val modelContent = candidate.optJSONObject("content")
                ?: return@withContext AgentResponse(
                    reply = "Done!",
                    actions = collectedBadges,
                    usedGemini = true
                )
            val parts = modelContent.optJSONArray("parts") ?: JSONArray()

            val functionCalls = mutableListOf<JSONObject>()
            val textBuilder = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                if (part.has("functionCall")) {
                    functionCalls.add(part.getJSONObject("functionCall"))
                } else if (part.has("text") && !part.optBoolean("thought", false)) {
                    textBuilder.append(part.getString("text"))
                }
            }

            if (functionCalls.isEmpty()) {
                val finalReply = textBuilder.toString().trim().ifBlank { "Done!" }
                return@withContext AgentResponse(
                    reply = finalReply,
                    actions = collectedBadges,
                    usedGemini = true
                )
            }

            contents.put(modelContent)

            val responseParts = JSONArray()
            var needsFreshScreen = false
            var maxWaitMs = 0L

            for (call in functionCalls) {
                currentCoroutineContext().ensureActive()
                val fnName = call.getString("name")
                val fnArgs = call.optJSONObject("args") ?: JSONObject()

                if (fnName == "speak_progress") {
                    val msg = fnArgs.optString("message").trim()
                    if (msg.isNotEmpty()) {
                        callbacks.onSpeakProgress(msg)
                    }
                    responseParts.put(
                        functionResponsePart(
                            name = fnName,
                            success = true,
                            summary = "Spoken to user."
                        )
                    )
                    continue
                }

                if (fnName == "ask_confirmation") {
                    val prompt = fnArgs.optString("prompt").ifBlank { "Should I continue with this action?" }
                    val risk = fnArgs.optString("risk_summary").ifBlank { "Sensitive action confirmation" }
                    callbacks.onStepUpdate(step, stepLimit, "Waiting for approval…", NovaAccessibilityService.currentPackage.value)
                    val approved = callbacks.onAskConfirmation(prompt, risk)
                    collectedBadges.add(
                        ActionBadge(if (approved) "Approved" else "Cancelled by user", approved)
                    )
                    responseParts.put(
                        functionResponsePart(
                            name = fnName,
                            success = approved,
                            summary = if (approved) {
                                "User APPROVED this action. You may proceed."
                            } else {
                                "User CANCELLED this action. Do NOT proceed; acknowledge and stop."
                            }
                        )
                    )
                    if (!approved) {
                        return@withContext AgentResponse(
                            reply = "Okay, maine action cancel kar diya.",
                            actions = collectedBadges,
                            usedGemini = true
                        )
                    }
                    continue
                }

                callbacks.onStepUpdate(
                    step,
                    stepLimit,
                    describeToolLabel(fnName, fnArgs),
                    NovaAccessibilityService.currentPackage.value
                )

                val execResult = executor.execute(fnName, fnArgs)
                collectedBadges.add(ActionBadge(execResult.badgeLabel, execResult.success))

                if (execResult.waitAfterMs > maxWaitMs) {
                    maxWaitMs = execResult.waitAfterMs
                }
                if (isUiChangingTool(fnName)) {
                    needsFreshScreen = true
                }

                responseParts.put(
                    functionResponsePart(
                        name = fnName,
                        success = execResult.success,
                        summary = execResult.summary
                    )
                )
            }

            if (needsFreshScreen && hasScreenControl) {
                if (maxWaitMs > 0L) {
                    delay(maxWaitMs)
                } else {
                    delay(650L)
                }
                currentCoroutineContext().ensureActive()
                val updatedSnap = accessibilityService?.captureSnapshot(includeScreenshot = useScreenVision)
                if (updatedSnap != null) {
                    callbacks.onStepUpdate(
                        step,
                        stepLimit,
                        "Reading ${updatedSnap.appLabel}…",
                        updatedSnap.packageName
                    )
                    responseParts.put(
                        JSONObject().put(
                            "text",
                            "\n[UPDATED SCREEN AFTER STEP $step]\n${updatedSnap.compactDescription}"
                        )
                    )
                    appendScreenshotPart(responseParts, updatedSnap)
                }
            }

            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", responseParts)
            )
        }

        AgentResponse(
            reply = "Maine $stepLimit steps chalaye aur kaam rok diya taaki loop lamba na ho. Dekh kar batayein aage kya karna hai!",
            actions = collectedBadges,
            usedGemini = true
        )
    }

    private fun isUiChangingTool(name: String): Boolean {
        return name in setOf(
            "open_app",
            "open_website",
            "search_youtube",
            "open_settings",
            "send_sms",
            "send_whatsapp",
            "dial_number",
            "set_alarm",
            "set_timer",
            "add_calendar_event",
            "click_element",
            "click_text",
            "long_press_element",
            "type_text",
            "press_enter",
            "tap_coordinates",
            "scroll_screen",
            "swipe_screen",
            "press_back",
            "press_home",
            "open_recents",
            "open_notifications",
            "wait_seconds",
            "read_screen"
        )
    }

    private fun describeToolLabel(name: String, args: JSONObject): String {
        return when (name) {
            "open_app" -> "Opening ${args.optString("app_name")}"
            "search_youtube" -> "Searching YouTube: ${args.optString("query")}"
            "open_website" -> "Opening ${args.optString("url_or_query").take(24)}"
            "read_screen" -> "Reading screen…"
            "click_element" -> "Tapping item [${args.optInt("element_id")}]"
            "click_text" -> "Tapping \"${args.optString("text").take(20)}\""
            "long_press_element" -> "Long-pressing [${args.optInt("element_id")}]"
            "type_text" -> "Typing \"${args.optString("text").take(18)}\""
            "press_enter" -> "Pressing Enter"
            "tap_coordinates" -> "Tapping (${args.optInt("x")}, ${args.optInt("y")})"
            "scroll_screen" -> "Scrolling ${args.optString("direction", "down")}"
            "swipe_screen" -> "Swiping screen"
            "press_back" -> "Going back"
            "press_home" -> "Going Home"
            "open_recents" -> "Opening Recents"
            "open_notifications" -> "Opening Notifications"
            "wait_seconds" -> "Waiting for app…"
            "toggle_flashlight" -> if (args.optBoolean("enabled", true)) "Flashlight ON" else "Flashlight OFF"
            "adjust_volume" -> "Adjusting volume"
            else -> "Running $name"
        }
    }

    private fun functionResponsePart(name: String, success: Boolean, summary: String): JSONObject {
        return JSONObject().put(
            "functionResponse",
            JSONObject()
                .put("name", name)
                .put(
                    "response",
                    JSONObject()
                        .put("success", success)
                        .put("result", summary)
                )
        )
    }

    private fun appendScreenshotPart(parts: JSONArray, snapshot: ScreenSnapshot) {
        val b64 = snapshot.screenshotBase64 ?: return
        parts.put(
            JSONObject().put(
                "inlineData",
                JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", b64)
            )
        )
    }

    private fun stripOldInlineData(contents: JSONArray) {
        if (contents.length() <= 1) return
        for (i in 0 until contents.length() - 1) {
            val turn = contents.optJSONObject(i) ?: continue
            val parts = turn.optJSONArray("parts") ?: continue
            val cleaned = JSONArray()
            for (j in 0 until parts.length()) {
                val p = parts.optJSONObject(j) ?: continue
                if (!p.has("inlineData")) {
                    cleaned.put(p)
                }
            }
            turn.put("parts", cleaned)
        }
    }

    private fun postJson(urlString: String, body: JSONObject): JSONObject {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 35000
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
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            conn.disconnect()
        }
    }

    private fun buildToolDeclarations(): JSONArray = JSONArray().apply {
        // Screen control & UI automation tools
        put(
            tool(
                name = "read_screen",
                description = "Refresh and read the current app screen UI hierarchy and screenshot.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "click_element",
                description = "Tap a UI element using its integer ID [n] from the latest [CURRENT SCREEN] dump.",
                properties = JSONObject().put(
                    "element_id",
                    prop("INTEGER", "Element ID from the latest screen list")
                ),
                required = listOf("element_id")
            )
        )
        put(
            tool(
                name = "click_text",
                description = "Find and tap an element on screen by matching visible text or content description.",
                properties = JSONObject().put(
                    "text",
                    prop("STRING", "Visible label or button text to tap")
                ),
                required = listOf("text")
            )
        )
        put(
            tool(
                name = "long_press_element",
                description = "Long-press a UI element by ID from the latest screen dump.",
                properties = JSONObject().put(
                    "element_id",
                    prop("INTEGER", "Element ID to long press")
                ),
                required = listOf("element_id")
            )
        )
        put(
            tool(
                name = "type_text",
                description = "Type text into an editable field (search bar, message box, etc.). Set element_id to -1 to type into the currently focused field.",
                properties = JSONObject()
                    .put("element_id", prop("INTEGER", "Target input element ID, or -1 for focused input"))
                    .put("text", prop("STRING", "Text to type"))
                    .put("press_enter", prop("BOOLEAN", "True to press keyboard Enter/Search after typing"))
                    .put("clear_first", prop("BOOLEAN", "True to replace existing text (default true)")),
                required = listOf("text")
            )
        )
        put(
            tool(
                name = "press_enter",
                description = "Press keyboard Enter / Search / Go on the active input field.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "tap_coordinates",
                description = "Tap exact (x, y) pixel coordinates on screen when an icon/button has no readable element ID.",
                properties = JSONObject()
                    .put("x", prop("INTEGER", "X pixel coordinate"))
                    .put("y", prop("INTEGER", "Y pixel coordinate")),
                required = listOf("x", "y")
            )
        )
        put(
            tool(
                name = "scroll_screen",
                description = "Scroll the current screen in a direction.",
                properties = JSONObject().put(
                    "direction",
                    prop("STRING", "One of: down, up, left, right")
                ),
                required = listOf("direction")
            )
        )
        put(
            tool(
                name = "swipe_screen",
                description = "Perform a custom swipe gesture between two screen pixel points.",
                properties = JSONObject()
                    .put("start_x", prop("INTEGER", "Start X pixel"))
                    .put("start_y", prop("INTEGER", "Start Y pixel"))
                    .put("end_x", prop("INTEGER", "End X pixel"))
                    .put("end_y", prop("INTEGER", "End Y pixel"))
                    .put("duration_ms", prop("INTEGER", "Duration in ms (default 350)")),
                required = listOf("start_x", "start_y", "end_x", "end_y")
            )
        )
        put(
            tool(
                name = "press_back",
                description = "Press Android Back button.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "press_home",
                description = "Press Android Home button.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "open_recents",
                description = "Open the Recent Apps switcher.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "open_notifications",
                description = "Pull down the Android notification shade.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "wait_seconds",
                description = "Wait briefly while an app, page, or video finishes loading.",
                properties = JSONObject().put(
                    "seconds",
                    prop("NUMBER", "Seconds to wait (0.5 to 10)")
                ),
                required = listOf("seconds")
            )
        )
        put(
            tool(
                name = "speak_progress",
                description = "Speak a very short status update aloud to the user mid-task without finishing.",
                properties = JSONObject().put(
                    "message",
                    prop("STRING", "Short progress update in the user's language")
                ),
                required = listOf("message")
            )
        )
        put(
            tool(
                name = "ask_confirmation",
                description = "Pause and ask the user for explicit Yes/No approval before a risky or irreversible action (payments, purchases, account deletion, etc.).",
                properties = JSONObject()
                    .put("prompt", prop("STRING", "Clear question to show and speak to the user"))
                    .put("risk_summary", prop("STRING", "Short reason confirmation is needed")),
                required = listOf("prompt")
            )
        )

        // Core Android app & device tools
        put(
            tool(
                name = "open_app",
                description = "Open any installed Android app by name (e.g., YouTube, WhatsApp, Camera, Chrome, Maps, Instagram, Spotify, Settings, Paytm, Amazon).",
                properties = JSONObject().put("app_name", prop("STRING", "Name of the app to launch")),
                required = listOf("app_name")
            )
        )
        put(
            tool(
                name = "open_website",
                description = "Open a website URL or run a Google search in the browser.",
                properties = JSONObject().put("url_or_query", prop("STRING", "URL or search query")),
                required = listOf("url_or_query")
            )
        )
        put(
            tool(
                name = "search_youtube",
                description = "Open YouTube search results for a video or song query. Afterwards inspect the screen and click a video if the user asked to play it.",
                properties = JSONObject().put("query", prop("STRING", "Search query for YouTube")),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "toggle_flashlight",
                description = "Turn the device flashlight/torch on or off.",
                properties = JSONObject().put("enabled", prop("BOOLEAN", "True for ON, false for OFF")),
                required = listOf("enabled")
            )
        )
        put(
            tool(
                name = "set_alarm",
                description = "Set an alarm in the Clock app (24-hour format).",
                properties = JSONObject()
                    .put("hour", prop("INTEGER", "Hour 0-23"))
                    .put("minute", prop("INTEGER", "Minute 0-59"))
                    .put("label", prop("STRING", "Alarm label")),
                required = listOf("hour", "minute")
            )
        )
        put(
            tool(
                name = "set_timer",
                description = "Start a countdown timer in the Clock app.",
                properties = JSONObject()
                    .put("seconds", prop("INTEGER", "Duration in seconds"))
                    .put("label", prop("STRING", "Timer label")),
                required = listOf("seconds")
            )
        )
        put(
            tool(
                name = "dial_number",
                description = "Open the Phone dialer with a phone number ready.",
                properties = JSONObject().put("phone_number", prop("STRING", "Phone number digits")),
                required = listOf("phone_number")
            )
        )
        put(
            tool(
                name = "send_sms",
                description = "Open SMS messaging app with an optional number and prefilled message.",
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
                    .put("phone_number", prop("STRING", "Phone number with country code if known"))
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
                    prop("STRING", "One of: main, wifi, bluetooth, display, sound, battery, airplane, apps, location, accessibility")
                ),
                required = listOf("section")
            )
        )
        put(
            tool(
                name = "add_note",
                description = "Save a note, task, or reminder inside Nova Agent.",
                properties = JSONObject().put("content", prop("STRING", "Note content")),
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
                properties = JSONObject().put("query", prop("STRING", "Matching words")),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "delete_note",
                description = "Delete a saved note/task.",
                properties = JSONObject().put("query", prop("STRING", "Matching words")),
                required = listOf("query")
            )
        )
        put(
            tool(
                name = "add_calendar_event",
                description = "Open Calendar to create a new event.",
                properties = JSONObject()
                    .put("title", prop("STRING", "Event title"))
                    .put("description", prop("STRING", "Optional details")),
                required = listOf("title")
            )
        )
        put(
            tool(
                name = "get_device_status",
                description = "Get battery level, charging state, date, and time.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        put(
            tool(
                name = "calculate_math",
                description = "Evaluate a math expression accurately.",
                properties = JSONObject().put("expression", prop("STRING", "Math expression")),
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
