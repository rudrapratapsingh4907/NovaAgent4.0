package com.nova.agent.agent

import com.nova.agent.data.ActionBadge
import com.nova.agent.data.AgentResponse
import java.util.Locale

class LocalAgentBrain(private val executor: ActionExecutor) {

    fun process(rawInput: String, userName: String = ""): AgentResponse {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.getDefault())

        if (lower.isEmpty()) {
            return AgentResponse("I didn't catch anything. Try typing or speaking a command!")
        }

        // Flashlight / Torch
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("flash light")) {
            val turnOff = lower.contains("off") || lower.contains("stop") || lower.contains("close") || lower.contains("disable")
            val result = executor.toggleFlashlight(!turnOff)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Notes: show / list
        if (Regex("(show|list|read|view|what('?s| are)).*(note|notes|task|tasks|todo|to-do|reminder|reminders)").containsMatchIn(lower) ||
            lower == "notes" || lower == "my notes" || lower == "tasks"
        ) {
            val result = executor.listNotes()
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Notes: complete / done
        Regex("(complete|finish|mark done|check off|done with)\\s+(?:note|task|todo)?\\s*(.+)").find(text)?.let { match ->
            val target = match.groupValues[2].trim()
            if (target.isNotEmpty()) {
                val result = executor.completeNote(target)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
        }

        // Notes: delete / remove
        Regex("(delete|remove)\\s+(?:note|task|todo|reminder)?\\s*(.+)").find(text)?.let { match ->
            val target = match.groupValues[2].trim()
            if (target.isNotEmpty()) {
                val result = executor.deleteNote(target)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
        }

        // Notes: add / save / remind me
        Regex("^(?:add|create|save|take|new)\\s+(?:a\\s+)?(?:note|task|todo|to-do|reminder)\\s*[:\\-]?\\s*(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val content = match.groupValues[1].trim()
                if (content.isNotEmpty()) {
                    val result = executor.addNote(content)
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }
        Regex("^remember(?:\\s+to|\\s+that)?\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val content = match.groupValues[1].trim()
                if (content.isNotEmpty()) {
                    val result = executor.addNote(content)
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }
        Regex("^remind\\s+me\\s+to\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val content = match.groupValues[1].trim()
                if (content.isNotEmpty()) {
                    val result = executor.addNote(content)
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }

        // Timer
        if (lower.contains("timer") || lower.contains("countdown")) {
            val seconds = parseDurationSeconds(lower) ?: 60
            val result = executor.setTimer(seconds, "Nova Timer")
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Alarm
        if (lower.contains("alarm") || lower.startsWith("wake me")) {
            val (hour, minute) = parseAlarmTime(lower) ?: (7 to 0)
            val result = executor.setAlarm(hour, minute, "Nova Alarm")
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Calendar event
        if (lower.contains("calendar event") || lower.contains("add event") || lower.contains("schedule")) {
            val title = text
                .replace(Regex("^(add|create|schedule)\\s+(a\\s+)?(calendar\\s+)?(event|meeting)?\\s*(for|called|named)?\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "New Event" }
            val result = executor.addCalendarEvent(title, "Created with Nova Agent")
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Volume controls
        if (lower.contains("volume") || lower.contains("mute") || lower.contains("louder") || lower.contains("quieter")) {
            val pctMatch = Regex("(\\d{1,3})\\s*%?").find(lower)
            val result = when {
                lower.contains("mute") || lower.contains("silent") -> executor.adjustVolume("mute", 0)
                lower.contains("max") || lower.contains("full") -> executor.adjustVolume("max", 100)
                pctMatch != null && (lower.contains("set") || lower.contains("to") || lower.contains("%")) ->
                    executor.adjustVolume("set", pctMatch.groupValues[1].toIntOrNull() ?: 50)
                lower.contains("down") || lower.contains("lower") || lower.contains("decrease") || lower.contains("quieter") ->
                    executor.adjustVolume("down", -1)
                else -> executor.adjustVolume("up", -1)
            }
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // WhatsApp message
        if (lower.contains("whatsapp")) {
            val phone = Regex("(\\+?\\d{7,15})").find(text)?.groupValues?.get(1).orEmpty()
            val msg = text
                .replace(Regex("^(send|message|open)?\\s*(a\\s+)?whatsapp\\s*(message)?\\s*(to)?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(phone, "")
                .replace(Regex("^(saying|that|:)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            if (msg.isEmpty() && phone.isEmpty()) {
                val result = executor.openApp("WhatsApp")
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
            val result = executor.sendWhatsApp(phone, msg)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // SMS / Text
        if (lower.startsWith("send sms") || lower.startsWith("text ") || lower.startsWith("send message") || lower.startsWith("sms ")) {
            val phone = Regex("(\\+?\\d{7,15})").find(text)?.groupValues?.get(1).orEmpty()
            val msg = text
                .replace(Regex("^(send\\s+sms|send\\s+message|text|sms)\\s*(to)?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(phone, "")
                .replace(Regex("^(saying|that|:)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            val result = executor.sendSms(phone, msg)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Phone call / dial
        if (lower.startsWith("call ") || lower.startsWith("dial ")) {
            val digits = Regex("(\\+?\\d[\\d\\s\\-]{4,}\\d)").find(text)?.groupValues?.get(1).orEmpty()
            if (digits.isNotEmpty()) {
                val result = executor.dialNumber(digits)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
            val result = executor.openApp("Phone")
            return AgentResponse(
                "Opened the Phone app so you can choose who to call. (Tip: say a number like \"call 9876543210\" to dial directly!)",
                listOf(ActionBadge(result.badgeLabel, result.success))
            )
        }

        // YouTube search / play
        if (lower.contains("youtube") && (lower.contains("search") || lower.contains("play") || lower.contains("find"))) {
            val query = text
                .replace(Regex("^(search|play|find|watch)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*(on|in)\\s+youtube\\s*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("youtube\\s*(for|search)?\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            val result = executor.searchYouTube(query)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Device settings shortcuts
        val settingsKeywords = listOf("wifi", "wi-fi", "bluetooth", "display", "brightness", "sound setting", "battery saver", "airplane mode", "location setting", "app setting")
        if (settingsKeywords.any { lower.contains(it) }) {
            val section = when {
                lower.contains("wifi") || lower.contains("wi-fi") -> "wifi"
                lower.contains("bluetooth") -> "bluetooth"
                lower.contains("display") || lower.contains("brightness") -> "display"
                lower.contains("sound") -> "sound"
                lower.contains("battery") -> "battery"
                lower.contains("airplane") -> "airplane"
                lower.contains("location") -> "location"
                lower.contains("app") -> "apps"
                else -> "main"
            }
            val result = executor.openSettings(section)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Device status: time, date, battery
        if (lower.contains("battery") || lower.contains("what time") || lower.contains("current time") ||
            lower == "time" || lower.contains("what date") || lower.contains("what day") || lower.contains("today's date")
        ) {
            val result = executor.getDeviceStatus()
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Open website / Google search
        Regex("^(?:search|google|look up|find)\\s+(?:google\\s+for\\s+|for\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val query = match.groupValues[1].trim()
                if (query.isNotEmpty()) {
                    val result = executor.openWebsite(query)
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }

        // Open app or website
        Regex("^(?:open|launch|start)\\s+(.+)", RegexOption.IGNORE_CASE).find(text)?.let { match ->
            val target = match.groupValues[1].trim().trimEnd('.')
            if (target.contains(".") && !target.contains(" ")) {
                val result = executor.openWebsite(target)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
            val result = executor.openApp(target)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Quick calculator
        val mathCandidate = lower
            .removePrefix("calculate ")
            .removePrefix("what is ")
            .removePrefix("what's ")
            .removeSuffix("?")
            .trim()
        if (Regex("^[\\d\\s+\\-*/().%^×÷]+$").matches(mathCandidate) &&
            Regex("[+\\-*/%^×÷]").containsMatchIn(mathCandidate)
        ) {
            val result = executor.calculateMath(mathCandidate)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Friendly chat, jokes, help
        val greeting = if (userName.isNotBlank()) "Hi $userName!" else "Hi!"
        return when {
            Regex("^(hi|hello|hey|hii|yo|good morning|good afternoon|good evening)\\b").containsMatchIn(lower) -> {
                AgentResponse("$greeting I'm Nova, your AI agent. You can talk or type to me—try \"Turn on flashlight\", \"Set a 5 minute timer\", \"Add note: Buy groceries\", or \"Open YouTube\".")
            }
            lower.contains("joke") -> {
                val jokes = listOf(
                    "Why did the smartphone need glasses? Because it lost all its contacts!",
                    "Why do programmers prefer dark mode? Because light attracts bugs!",
                    "What did the AI say to the battery? Thanks for keeping me charged up!"
                )
                AgentResponse(jokes.random())
            }
            lower.contains("thank") -> {
                AgentResponse("You're welcome! Let me know what you'd like me to do next.")
            }
            lower.contains("who are you") || lower.contains("your name") -> {
                AgentResponse("I'm Nova Agent, your voice and text assistant for Android. I work offline for device actions, and you can add a free Gemini API key in Settings for full AI conversations!")
            }
            lower.contains("help") || lower.contains("what can you do") -> {
                AgentResponse(
                    "Here's what I can do right now:\n" +
                        "• Open apps: \"Open YouTube\", \"Open Camera\"\n" +
                        "• Flashlight: \"Turn on flashlight\", \"Flashlight off\"\n" +
                        "• Alarms & timers: \"Set alarm for 7:30 AM\", \"Set a 5 minute timer\"\n" +
                        "• Calls & messages: \"Call 9876543210\", \"WhatsApp hi!\"\n" +
                        "• Notes & tasks: \"Add note: Buy milk\", \"Show my notes\"\n" +
                        "• Volume & settings: \"Volume 50%\", \"Open Wi-Fi settings\"\n" +
                        "• Search & math: \"Search Google for pasta\", \"Calculate 24 * 12\"\n" +
                        "• Status: \"What's my battery?\"\n\n" +
                        "Want me to answer general questions too? Tap Settings (gear icon) and add a free Gemini API key!"
                )
            }
            else -> {
                AgentResponse(
                    "I'm currently in Offline Built-in Mode, so I didn't recognize that command. " +
                        "Try saying \"help\" to see actions I can run right now—or tap the Settings icon to add a free Gemini API key so I can understand anything and chat freely!"
                )
            }
        }
    }

    private fun parseDurationSeconds(lower: String): Int? {
        var total = 0
        var matched = false
        Regex("(\\d+)\\s*(hour|hours|hr|hrs|h)\\b").findAll(lower).forEach {
            total += (it.groupValues[1].toIntOrNull() ?: 0) * 3600
            matched = true
        }
        Regex("(\\d+)\\s*(minute|minutes|min|mins|m)\\b").findAll(lower).forEach {
            total += (it.groupValues[1].toIntOrNull() ?: 0) * 60
            matched = true
        }
        Regex("(\\d+)\\s*(second|seconds|sec|secs|s)\\b").findAll(lower).forEach {
            total += it.groupValues[1].toIntOrNull() ?: 0
            matched = true
        }
        if (matched && total > 0) return total
        val plainNum = Regex("(\\d+)").find(lower)?.groupValues?.get(1)?.toIntOrNull()
        return if (plainNum != null && plainNum > 0) plainNum * 60 else null
    }

    private fun parseAlarmTime(lower: String): Pair<Int, Int>? {
        val match = Regex("(\\d{1,2})(?::|\\s)(\\d{2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)?").find(lower)
            ?: Regex("(\\d{1,2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)").find(lower)
            ?: return null

        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = if (match.groupValues.size > 3) {
            match.groupValues[2].toIntOrNull() ?: 0
        } else 0
        val meridiem = if (match.groupValues.size > 3) {
            match.groupValues[3]
        } else {
            match.groupValues[2]
        }.lowercase(Locale.getDefault())

        if (meridiem.startsWith("p") && hour in 1..11) hour += 12
        if (meridiem.startsWith("a") && hour == 12) hour = 0
        return hour.coerceIn(0, 23) to minute.coerceIn(0, 59)
    }
}
