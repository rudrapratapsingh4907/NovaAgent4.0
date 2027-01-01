package com.nova.agent.agent

import com.nova.agent.accessibility.NovaAccessibilityService
import com.nova.agent.data.ActionBadge
import com.nova.agent.data.AgentResponse
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale

class LocalAgentBrain(private val executor: ActionExecutor) {

    suspend fun process(rawInput: String, userName: String = ""): AgentResponse {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.getDefault())

        if (lower.isEmpty()) {
            return AgentResponse("Kuch sunai nahi diya. Dubara boliye ya type kijiye!")
        }

        // Screen reading / UI inspection (English & Hinglish)
        if (lower.contains("what's on screen") || lower.contains("what is on screen") ||
            lower.contains("read screen") || lower.contains("describe screen") ||
            lower.contains("screen pe kya") || lower.contains("screen par kya") ||
            lower.contains("screen dekho") || lower.contains("screen batao") ||
            lower.contains("see my screen")
        ) {
            val result = executor.describeScreenBrief()
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Navigation global actions
        if (lower in listOf("back", "go back", "press back", "peeche jao", "piche jao", "wapas jao")) {
            val result = executor.execute("press_back", JSONObject())
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }
        if (lower in listOf("home", "go home", "home screen", "home pe jao", "home par jao")) {
            val result = executor.execute("press_home", JSONObject())
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }
        if (lower.contains("recent apps") || lower == "recents" || lower.contains("recent dikhao")) {
            val result = executor.execute("open_recents", JSONObject())
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }
        if (lower.contains("open notification") || lower.contains("show notification") || lower.contains("notification kholo")) {
            val result = executor.execute("open_notifications", JSONObject())
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Scroll & swipe gestures
        if (lower.contains("scroll") || lower.contains("swipe") ||
            lower.contains("neeche") && lower.contains("karo") ||
            lower.contains("upar") && lower.contains("karo")
        ) {
            val dir = when {
                lower.contains("up") || lower.contains("upar") -> "up"
                lower.contains("left") || lower.contains("baaye") -> "left"
                lower.contains("right") || lower.contains("daaye") -> "right"
                else -> "down"
            }
            val result = executor.execute("scroll_screen", JSONObject().put("direction", dir))
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // Tap / click visible text on screen
        Regex("^(?:tap|click|press|select|hit)\\s+(?:on\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val target = match.groupValues[1].trim().trimEnd('.')
                if (target.isNotEmpty()) {
                    val result = executor.execute("click_text", JSONObject().put("text", target))
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }
        Regex("^(.+?)\\s+(?:pe|par)\\s+(?:click|tap|daba|dabao|karo)\\b.*", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val target = match.groupValues[1].trim()
                if (target.isNotEmpty() && !target.lowercase(Locale.getDefault()).contains("screen")) {
                    val result = executor.execute("click_text", JSONObject().put("text", target))
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }

        // Type text into active input field
        Regex("^(?:type|write|enter|likho)\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(text)?.let { match ->
                val content = match.groupValues[1].trim()
                if (content.isNotEmpty()) {
                    val pressEnter = lower.contains("and search") || lower.contains("and send")
                    val clean = content
                        .replace(Regex("\\s+and\\s+(search|send)$", RegexOption.IGNORE_CASE), "")
                        .trim()
                    val result = executor.execute(
                        "type_text",
                        JSONObject()
                            .put("element_id", -1)
                            .put("text", clean)
                            .put("press_enter", pressEnter)
                    )
                    return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
                }
            }

        // Flashlight / Torch (English & Hinglish)
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("flash light")) {
            val turnOff = lower.contains("off") || lower.contains("stop") || lower.contains("close") ||
                lower.contains("disable") || lower.contains("band")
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

        // Volume controls (English & Hinglish)
        if (lower.contains("volume") || lower.contains("mute") || lower.contains("louder") ||
            lower.contains("quieter") || lower.contains("awaz") || lower.contains("sound")
        ) {
            val pctMatch = Regex("(\\d{1,3})\\s*%?").find(lower)
            val result = when {
                lower.contains("mute") || lower.contains("silent") || lower.contains("band") ->
                    executor.adjustVolume("mute", 0)
                lower.contains("max") || lower.contains("full") ->
                    executor.adjustVolume("max", 100)
                pctMatch != null && (lower.contains("set") || lower.contains("to") || lower.contains("%")) ->
                    executor.adjustVolume("set", pctMatch.groupValues[1].toIntOrNull() ?: 50)
                lower.contains("down") || lower.contains("lower") || lower.contains("decrease") ||
                    lower.contains("quieter") || lower.contains("kam") ->
                    executor.adjustVolume("down", -1)
                else -> executor.adjustVolume("up", -1)
            }
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }

        // YouTube chained search & optional auto-play
        if (lower.contains("youtube") && (lower.contains("search") || lower.contains("play") ||
                lower.contains("find") || lower.contains("chalao") || lower.contains("bajao") || lower.contains("lagao"))
        ) {
            val wantsPlay = lower.contains("play") || lower.contains("chalao") ||
                lower.contains("bajao") || lower.contains("lagao")
            val query = text
                .replace(Regex("^(open|launch)?\\s*youtube\\s*(kholo|and|aur|par|pe|for|search)?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^(search|play|find|watch)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*(on|in)\\s+youtube\\s*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*(chalao|bajao|lagao|search karo|kholo)\\s*$", RegexOption.IGNORE_CASE), "")
                .trim()
            val searchRes = executor.searchYouTube(query)
            val badges = mutableListOf(ActionBadge(searchRes.badgeLabel, searchRes.success))

            if (searchRes.success && wantsPlay && NovaAccessibilityService.getInstance() != null) {
                delay(2400L)
                val service = NovaAccessibilityService.getInstance()
                val snap = service?.captureSnapshot(includeScreenshot = false)
                val videoTarget = snap?.elements?.firstOrNull { el ->
                    el.top > (snap.screenHeight * 0.16f) &&
                        el.bottom < (snap.screenHeight * 0.85f) &&
                        el.displayLabel.length >= 10 &&
                        !el.displayLabel.contains("Search", true) &&
                        !el.displayLabel.contains("Shorts", true) &&
                        !el.displayLabel.contains("Filter", true)
                }
                if (videoTarget != null && service != null) {
                    val clickRes = service.clickElement(videoTarget.id)
                    badges.add(ActionBadge(clickRes.badgeLabel, clickRes.success))
                    return AgentResponse(
                        "YouTube par \"$query\" search karke video play kar diya!",
                        badges
                    )
                }
            }
            return AgentResponse(searchRes.summary, badges)
        }

        // WhatsApp message
        if (lower.contains("whatsapp")) {
            val phone = Regex("(\\+?\\d{7,15})").find(text)?.groupValues?.get(1).orEmpty()
            val msg = text
                .replace(Regex("^(send|message|open)?\\s*(a\\s+)?whatsapp\\s*(message)?\\s*(to|kholo)?\\s*", RegexOption.IGNORE_CASE), "")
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
                "Opened the Phone app. Say a number like \"call 9876543210\" or add a Gemini key for full contact navigation!",
                listOf(ActionBadge(result.badgeLabel, result.success))
            )
        }

        // Device settings shortcuts
        val settingsKeywords = listOf("wifi", "wi-fi", "bluetooth", "display", "brightness", "battery saver", "airplane mode", "location setting", "app setting", "accessibility")
        if (settingsKeywords.any { lower.contains(it) }) {
            val section = when {
                lower.contains("accessibility") -> "accessibility"
                lower.contains("wifi") || lower.contains("wi-fi") -> "wifi"
                lower.contains("bluetooth") -> "bluetooth"
                lower.contains("display") || lower.contains("brightness") -> "display"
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
            lower == "time" || lower.contains("time kya") || lower.contains("what date") ||
            lower.contains("what day") || lower.contains("today's date")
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

        // Open app or website (English & Hinglish "<app> kholo")
        Regex("^(?:open|launch|start)\\s+(.+)", RegexOption.IGNORE_CASE).find(text)?.let { match ->
            val target = match.groupValues[1].trim().trimEnd('.')
            if (target.contains(".") && !target.contains(" ")) {
                val result = executor.openWebsite(target)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
            val result = executor.openApp(target)
            return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
        }
        Regex("^(.+?)\\s+(?:kholo|open karo|chalu karo)$", RegexOption.IGNORE_CASE).find(text)?.let { match ->
            val target = match.groupValues[1].trim()
            if (target.isNotEmpty()) {
                val result = executor.openApp(target)
                return AgentResponse(result.summary, listOf(ActionBadge(result.badgeLabel, result.success)))
            }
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

        val greeting = if (userName.isNotBlank()) "Hi $userName!" else "Hi!"
        return when {
            Regex("^(hi|hello|hey|hii|yo|namaste|good morning|good afternoon|good evening)\\b").containsMatchIn(lower) -> {
                AgentResponse("$greeting Main Nova hoon. Floating bubble ya chat se bolo — jaise \"screen pe kya hai\", \"scroll down\", \"YouTube kholo aur lofi bajao\", ya Gemini API key lagao full autonomous multi-step AI ke liye!")
            }
            lower.contains("joke") -> {
                val jokes = listOf(
                    "Why did the smartphone need glasses? Because it lost all its contacts!",
                    "Why do programmers prefer dark mode? Because light attracts bugs!",
                    "What did the AI say to the battery? Thanks for keeping me charged up!"
                )
                AgentResponse(jokes.random())
            }
            lower.contains("thank") || lower.contains("shukriya") -> {
                AgentResponse("You're welcome! Batana aage kya karna hai.")
            }
            lower.contains("who are you") || lower.contains("your name") || lower.contains("kaun ho") -> {
                AgentResponse("Main Nova Agent hoon — aapka background voice aur screen-control Android AI assistant. Settings mein Gemini API key daalte hi main kisi bhi app ka UI dekh kar khud multi-step kaam kar sakta hoon!")
            }
            lower.contains("help") || lower.contains("what can you do") || lower.contains("madad") -> {
                AgentResponse(
                    "Main abhi bina API key ke yeh sab kar sakta hoon:\n" +
                        "• Screen Control: \"Screen pe kya hai\", \"Scroll down/up\", \"Tap <text>\", \"Type <text>\", \"Back\", \"Home\"\n" +
                        "• Chained Action: \"YouTube kholo aur lofi bajao\"\n" +
                        "• Apps & Tools: \"WhatsApp kholo\", \"Flashlight on/off\", \"Volume badhao\", \"Battery kitni hai\"\n" +
                        "• Alarms & Notes: \"Set a 5 minute timer\", \"Add note: Buy milk\"\n\n" +
                        "Kisi bhi app par full smart UI reasoning aur khud steps lene ke liye Settings mein free Gemini API key add karein!"
                )
            }
            else -> {
                AgentResponse(
                    "Abhi main Offline Built-in Mode mein hoon. Kisi bhi app ka UI samajh kar khud multi-step kaam karne ke liye Settings mein Gemini API key add karein — ya \"help\" bolkar built-in commands dekhein!"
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
