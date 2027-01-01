package com.nova.agent.agent

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import com.nova.agent.accessibility.NovaAccessibilityService
import com.nova.agent.data.ActionExecutionResult
import com.nova.agent.data.NoteItem
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

class ActionExecutor(
    private val context: Context,
    private val onNotesChanged: (List<NoteItem>) -> Unit,
    private val getNotes: () -> List<NoteItem>
) {

    suspend fun execute(toolName: String, args: JSONObject): ActionExecutionResult {
        return when (toolName) {
            "open_app" -> openApp(args.optString("app_name"))
            "open_website" -> openWebsite(args.optString("url_or_query"))
            "search_youtube" -> searchYouTube(args.optString("query"))
            "toggle_flashlight" -> toggleFlashlight(args.optBoolean("enabled", true))
            "set_alarm" -> setAlarm(
                hour = args.optInt("hour", 7),
                minute = args.optInt("minute", 0),
                label = args.optString("label", "Nova Alarm")
            )
            "set_timer" -> setTimer(
                seconds = args.optInt("seconds", 60),
                label = args.optString("label", "Nova Timer")
            )
            "dial_number" -> dialNumber(args.optString("phone_number"))
            "send_sms" -> sendSms(
                phoneNumber = args.optString("phone_number"),
                message = args.optString("message")
            )
            "send_whatsapp" -> sendWhatsApp(
                phoneNumber = args.optString("phone_number"),
                message = args.optString("message")
            )
            "adjust_volume" -> adjustVolume(
                mode = args.optString("mode", "up"),
                percent = if (args.has("percent")) args.optInt("percent", -1) else -1
            )
            "open_settings" -> openSettings(args.optString("section", "main"))
            "add_note" -> addNote(args.optString("content"))
            "list_notes" -> listNotes()
            "complete_note" -> completeNote(args.optString("query"))
            "delete_note" -> deleteNote(args.optString("query"))
            "add_calendar_event" -> addCalendarEvent(
                title = args.optString("title"),
                description = args.optString("description")
            )
            "get_device_status" -> getDeviceStatus()
            "calculate_math" -> calculateMath(args.optString("expression"))

            // Screen control & UI automation (AccessibilityService)
            "read_screen" -> readScreen()
            "click_element" -> requireAccessibility { it.clickElement(args.optInt("element_id", -1)) }
            "click_text" -> requireAccessibility { it.clickByText(args.optString("text")) }
            "long_press_element" -> requireAccessibility { it.longPressElement(args.optInt("element_id", -1)) }
            "type_text" -> requireAccessibility {
                it.typeText(
                    elementId = args.optInt("element_id", -1),
                    text = args.optString("text"),
                    pressEnter = args.optBoolean("press_enter", false),
                    clearFirst = args.optBoolean("clear_first", true)
                )
            }
            "press_enter" -> requireAccessibility { it.pressEnter() }
            "tap_coordinates" -> requireAccessibility {
                it.tapCoordinates(args.optInt("x", 0), args.optInt("y", 0))
            }
            "scroll_screen" -> requireAccessibility { it.scroll(args.optString("direction", "down")) }
            "swipe_screen" -> requireAccessibility {
                it.swipe(
                    startX = args.optInt("start_x", 500),
                    startY = args.optInt("start_y", 1400),
                    endX = args.optInt("end_x", 500),
                    endY = args.optInt("end_y", 500),
                    durationMs = args.optLong("duration_ms", 350L)
                )
            }
            "press_back" -> requireAccessibility { it.goBack() }
            "press_home" -> requireAccessibility { it.goHome() }
            "open_recents" -> requireAccessibility { it.openRecents() }
            "open_notifications" -> requireAccessibility { it.openNotifications() }
            "wait_seconds" -> {
                val secs = args.optDouble("seconds", 1.5).coerceIn(0.3, 10.0)
                delay((secs * 1000).toLong())
                ActionExecutionResult(true, "Waited ${secs}s", "Waited $secs seconds for the screen to update.")
            }

            else -> ActionExecutionResult(
                success = false,
                badgeLabel = "Unknown: $toolName",
                summary = "The action '$toolName' is not supported."
            )
        }
    }

    private suspend fun requireAccessibility(
        block: suspend (NovaAccessibilityService) -> ActionExecutionResult
    ): ActionExecutionResult {
        val service = NovaAccessibilityService.getInstance()
            ?: return ActionExecutionResult(
                success = false,
                badgeLabel = "Screen Control off",
                summary = "Nova Screen Control (Accessibility) is not enabled yet. Enable 'Nova Agent Screen Control' in Android Accessibility settings so I can read and control apps."
            )
        return block(service)
    }

    suspend fun readScreen(): ActionExecutionResult {
        return requireAccessibility { service ->
            val snap = service.captureSnapshot(includeScreenshot = false)
                ?: return@requireAccessibility ActionExecutionResult(
                    false,
                    "Screen unreadable",
                    "Could not read the active window."
                )
            ActionExecutionResult(
                success = true,
                badgeLabel = "Read ${snap.appLabel}",
                summary = snap.compactDescription
            )
        }
    }

    suspend fun describeScreenBrief(): ActionExecutionResult {
        return requireAccessibility { it.describeScreenBrief() }
    }

    private fun launchIntent(intent: Intent): Boolean {
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openApp(rawName: String): ActionExecutionResult {
        val name = rawName.trim()
        if (name.isEmpty()) {
            return ActionExecutionResult(false, "No app name given", "Please tell me which app to open.")
        }
        val lower = name.lowercase(Locale.getDefault())

        when (lower) {
            "camera", "cam" -> {
                val ok = launchIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) ||
                    launchByPackage("com.android.camera")
                return if (ok) {
                    ActionExecutionResult(true, "Opened Camera", "Opened the Camera app.", waitAfterMs = 1500L)
                } else {
                    ActionExecutionResult(false, "Camera unavailable", "Couldn't open the Camera app on this device.")
                }
            }
            "settings", "setting" -> return openSettings("main")
            "phone", "dialer", "calls" -> {
                val ok = launchIntent(Intent(Intent.ACTION_DIAL))
                return if (ok) ActionExecutionResult(true, "Opened Phone", "Opened the Phone dialer.", waitAfterMs = 1300L)
                else ActionExecutionResult(false, "Phone unavailable", "Couldn't open the Phone app.")
            }
            "messages", "sms", "text" -> {
                val ok = launchIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
                return if (ok) ActionExecutionResult(true, "Opened Messages", "Opened your messaging app.", waitAfterMs = 1300L)
                else ActionExecutionResult(false, "Messages unavailable", "Couldn't open Messages.")
            }
            "clock", "alarm", "alarms" -> {
                val ok = launchIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                return if (ok) ActionExecutionResult(true, "Opened Clock", "Opened the Clock app.", waitAfterMs = 1300L)
                else ActionExecutionResult(false, "Clock unavailable", "Couldn't open the Clock app.")
            }
        }

        val aliasMap = mapOf(
            "youtube" to "com.google.android.youtube",
            "yt" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "browser" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "email" to "com.google.android.gm",
            "spotify" to "com.spotify.music",
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "play store" to "com.android.vending",
            "playstore" to "com.android.vending",
            "calendar" to "com.google.android.calendar",
            "photos" to "com.google.android.apps.photos",
            "gallery" to "com.google.android.apps.photos",
            "files" to "com.google.android.apps.nbu.files",
            "telegram" to "org.telegram.messenger",
            "calculator" to "com.google.android.calculator",
            "calc" to "com.google.android.calculator",
            "google" to "com.google.android.googlequicksearchbox",
            "drive" to "com.google.android.apps.docs",
            "notes" to "com.google.android.keep",
            "keep" to "com.google.android.keep",
            "paytm" to "net.one97.paytm",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "amazon" to "in.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "zomato" to "com.application.zomato",
            "swiggy" to "in.swiggy.android",
            "snapchat" to "com.snapchat.android",
            "x" to "com.twitter.android",
            "twitter" to "com.twitter.android"
        )

        aliasMap[lower]?.let { pkg ->
            if (launchByPackage(pkg)) {
                val display = name.replaceFirstChar { it.uppercaseChar() }
                return ActionExecutionResult(true, "Opened $display", "Opened $display.", waitAfterMs = 1600L)
            }
        }

        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_DEFAULT_ONLY)

        val exactMatch = apps.firstOrNull {
            it.loadLabel(pm).toString().equals(name, ignoreCase = true)
        }
        val partialMatch = exactMatch ?: apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase(Locale.getDefault()).contains(lower) ||
                it.activityInfo.packageName.lowercase(Locale.getDefault()).contains(lower)
        }

        if (partialMatch != null) {
            val label = partialMatch.loadLabel(pm).toString()
            val launched = launchByPackage(partialMatch.activityInfo.packageName)
            if (launched) {
                return ActionExecutionResult(true, "Opened $label", "Opened $label.", waitAfterMs = 1600L)
            }
        }

        return ActionExecutionResult(
            success = false,
            badgeLabel = "App not found: $name",
            summary = "I couldn't find an installed app called '$name'. Make sure it's installed on your phone."
        )
    }

    private fun launchByPackage(pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return launchIntent(intent)
    }

    fun openWebsite(rawUrlOrQuery: String): ActionExecutionResult {
        val trimmed = rawUrlOrQuery.trim()
        if (trimmed.isEmpty()) {
            return ActionExecutionResult(false, "Missing search/URL", "Tell me what website or topic to search.")
        }
        val isUrl = trimmed.startsWith("http://", true) ||
            trimmed.startsWith("https://", true) ||
            (trimmed.contains(".") && !trimmed.contains(" "))

        val finalUrl = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            isUrl -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${URLEncoder.encode(trimmed, "UTF-8")}"
        }

        val ok = launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(finalUrl)))
        val label = if (isUrl) "Opened $trimmed" else "Searched: $trimmed"
        val summary = if (isUrl) "Opening $trimmed in your browser." else "Searching Google for \"$trimmed\"."
        return if (ok) ActionExecutionResult(true, label, summary, waitAfterMs = 1700L)
        else ActionExecutionResult(false, "Browser unavailable", "Could not open a web browser.")
    }

    fun searchYouTube(rawQuery: String): ActionExecutionResult {
        val query = rawQuery.trim()
        if (query.isEmpty()) return openApp("YouTube")
        val url = "https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
        }
        val ok = launchIntent(intent) || launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        return if (ok) {
            ActionExecutionResult(true, "YouTube: $query", "Searching YouTube for \"$query\".", waitAfterMs = 1800L)
        } else {
            ActionExecutionResult(false, "YouTube unavailable", "Could not search YouTube right now.")
        }
    }

    fun toggleFlashlight(enabled: Boolean): ActionExecutionResult {
        return runCatching {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camManager.cameraIdList.firstOrNull { id ->
                val chars = camManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                ActionExecutionResult(false, "No flashlight found", "This device doesn't have a camera flash.")
            } else {
                camManager.setTorchMode(cameraId, enabled)
                val state = if (enabled) "ON" else "OFF"
                ActionExecutionResult(true, "Flashlight $state", "Flashlight turned $state.")
            }
        }.getOrElse { err ->
            ActionExecutionResult(
                false,
                "Flashlight error",
                "Could not toggle flashlight: ${err.localizedMessage ?: "hardware unavailable"}."
            )
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String): ActionExecutionResult {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Nova Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val formatted = formatTime12Hour(h, m)
        return if (launchIntent(intent)) {
            ActionExecutionResult(true, "Alarm set: $formatted", "Opening Clock to set an alarm for $formatted.", waitAfterMs = 1200L)
        } else {
            ActionExecutionResult(false, "Alarm failed", "No clock app found to set the alarm.")
        }
    }

    fun setTimer(seconds: Int, label: String): ActionExecutionResult {
        val total = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, total)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Nova Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val durationText = formatDuration(total)
        return if (launchIntent(intent)) {
            ActionExecutionResult(true, "Timer set: $durationText", "Timer started for $durationText.", waitAfterMs = 1200L)
        } else {
            ActionExecutionResult(false, "Timer failed", "No clock app found to start the timer.")
        }
    }

    fun dialNumber(rawNumber: String): ActionExecutionResult {
        val cleaned = rawNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (cleaned.isEmpty()) {
            return ActionExecutionResult(false, "No phone number", "Please include a valid phone number.")
        }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned"))
        return if (launchIntent(intent)) {
            ActionExecutionResult(true, "Dialing $cleaned", "Opened the dialer with $cleaned.", waitAfterMs = 1200L)
        } else {
            ActionExecutionResult(false, "Dialer unavailable", "Could not open the phone dialer.")
        }
    }

    fun sendSms(phoneNumber: String, message: String): ActionExecutionResult {
        val num = phoneNumber.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$num")).apply {
            if (message.isNotBlank()) putExtra("sms_body", message)
        }
        return if (launchIntent(intent)) {
            val label = if (num.isNotEmpty()) "SMS ready: $num" else "SMS composer opened"
            ActionExecutionResult(true, label, "Opened your SMS app with the message ready.", waitAfterMs = 1400L)
        } else {
            ActionExecutionResult(false, "SMS unavailable", "Could not open your messaging app.")
        }
    }

    fun sendWhatsApp(phoneNumber: String, message: String): ActionExecutionResult {
        val num = phoneNumber.filter { it.isDigit() }
        val encoded = URLEncoder.encode(message, "UTF-8")
        val url = if (num.isNotEmpty()) {
            "https://wa.me/$num?text=$encoded"
        } else {
            "https://api.whatsapp.com/send?text=$encoded"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.whatsapp")
        }
        val ok = launchIntent(intent) || launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        return if (ok) {
            ActionExecutionResult(true, "WhatsApp opened", "Opened WhatsApp with your message ready.", waitAfterMs = 1600L)
        } else {
            ActionExecutionResult(false, "WhatsApp unavailable", "Could not open WhatsApp on this device.")
        }
    }

    fun adjustVolume(mode: String, percent: Int): ActionExecutionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

        return when (mode.lowercase(Locale.getDefault())) {
            "up", "increase", "louder" -> {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI
                )
                val newPct = ((audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) * 100).roundToInt()
                ActionExecutionResult(true, "Volume up ($newPct%)", "Turned media volume up to $newPct%.")
            }
            "down", "decrease", "lower", "quieter" -> {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI
                )
                val newPct = ((audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) * 100).roundToInt()
                ActionExecutionResult(true, "Volume down ($newPct%)", "Turned media volume down to $newPct%.")
            }
            "mute", "silent", "zero" -> {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                ActionExecutionResult(true, "Media muted", "Media volume muted.")
            }
            "max", "full" -> {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, AudioManager.FLAG_SHOW_UI)
                ActionExecutionResult(true, "Volume 100%", "Set media volume to maximum.")
            }
            "set" -> {
                val targetPct = percent.coerceIn(0, 100)
                val targetIdx = ((targetPct / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, AudioManager.FLAG_SHOW_UI)
                ActionExecutionResult(true, "Volume $targetPct%", "Set media volume to $targetPct%.")
            }
            else -> {
                val curPct = ((curVol.toFloat() / maxVol) * 100).roundToInt()
                ActionExecutionResult(true, "Volume is $curPct%", "Current media volume is $curPct%.")
            }
        }
    }

    fun openSettings(section: String): ActionExecutionResult {
        val (action, label) = when (section.lowercase(Locale.getDefault())) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS to "Wi-Fi Settings"
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth Settings"
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS to "Display Settings"
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS to "Sound Settings"
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS to "Battery Settings"
            "airplane", "flight" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS to "Airplane Mode"
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS to "App Settings"
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS to "Location Settings"
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS to "Accessibility Settings"
            else -> Settings.ACTION_SETTINGS to "Settings"
        }
        return if (launchIntent(Intent(action))) {
            ActionExecutionResult(true, "Opened $label", "Opened $label.", waitAfterMs = 1300L)
        } else {
            ActionExecutionResult(false, "Settings unavailable", "Could not open $label.")
        }
    }

    fun addNote(content: String): ActionExecutionResult {
        val clean = content.trim()
        if (clean.isEmpty()) {
            return ActionExecutionResult(false, "Empty note", "Tell me what you'd like to save in your note.")
        }
        val updated = listOf(NoteItem(content = clean)) + getNotes()
        onNotesChanged(updated)
        return ActionExecutionResult(true, "Note saved", "Added \"$clean\" to your notes and tasks.")
    }

    fun listNotes(): ActionExecutionResult {
        val notes = getNotes()
        if (notes.isEmpty()) {
            return ActionExecutionResult(true, "0 notes", "You don't have any notes or tasks yet.")
        }
        val lines = notes.mapIndexed { idx, item ->
            val box = if (item.isDone) "[Done]" else "[Todo]"
            "${idx + 1}. $box ${item.content}"
        }
        return ActionExecutionResult(
            true,
            "${notes.size} note(s)",
            "Here are your notes:\n" + lines.joinToString("\n")
        )
    }

    fun completeNote(query: String): ActionExecutionResult {
        val q = query.trim().lowercase(Locale.getDefault())
        val notes = getNotes()
        val match = notes.firstOrNull { !it.isDone && it.content.lowercase(Locale.getDefault()).contains(q) }
            ?: return ActionExecutionResult(false, "Note not found", "Couldn't find an active note matching \"$query\".")
        val updated = notes.map { if (it.id == match.id) it.copy(isDone = true) else it }
        onNotesChanged(updated)
        return ActionExecutionResult(true, "Marked done", "Marked \"${match.content}\" as done.")
    }

    fun deleteNote(query: String): ActionExecutionResult {
        val q = query.trim().lowercase(Locale.getDefault())
        val notes = getNotes()
        val match = notes.firstOrNull { it.content.lowercase(Locale.getDefault()).contains(q) }
            ?: return ActionExecutionResult(false, "Note not found", "Couldn't find a note matching \"$query\".")
        val updated = notes.filterNot { it.id == match.id }
        onNotesChanged(updated)
        return ActionExecutionResult(true, "Note deleted", "Deleted \"${match.content}\".")
    }

    fun addCalendarEvent(title: String, description: String): ActionExecutionResult {
        val start = System.currentTimeMillis() + 60 * 60 * 1000L
        val end = start + 60 * 60 * 1000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title.ifBlank { "New Event" })
            if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
        }
        return if (launchIntent(intent)) {
            ActionExecutionResult(true, "Calendar opened", "Opened Calendar to save \"${title.ifBlank { "New Event" }}\".", waitAfterMs = 1200L)
        } else {
            ActionExecutionResult(false, "Calendar unavailable", "No calendar app found on this device.")
        }
    }

    fun getDeviceStatus(): ActionExecutionResult {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1

        val now = Date()
        val timeText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
        val dateText = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(now)

        val batteryPart = if (pct >= 0) {
            "Battery is at $pct%${if (charging) " (charging)" else ""}."
        } else {
            "Battery level unavailable."
        }
        return ActionExecutionResult(
            true,
            if (pct >= 0) "Battery $pct% · $timeText" else timeText,
            "It is $timeText on $dateText. $batteryPart"
        )
    }

    fun calculateMath(rawExpr: String): ActionExecutionResult {
        val cleaned = rawExpr
            .replace("×", "*")
            .replace("÷", "/")
            .replace("x", "*", ignoreCase = true)
            .replace(",", "")
            .trim()
        return runCatching {
            val result = SimpleMathParser(cleaned).parse()
            val formatted = if (result % 1.0 == 0.0) {
                result.toLong().toString()
            } else {
                String.format(Locale.US, "%.4f", result).trimEnd('0').trimEnd('.')
            }
            ActionExecutionResult(true, "= $formatted", "$cleaned = $formatted")
        }.getOrElse {
            ActionExecutionResult(false, "Math error", "I couldn't calculate \"$rawExpr\". Try something like 25 * 4 + 10.")
        }
    }

    private fun formatTime12Hour(hour: Int, minute: Int): String {
        val suffix = if (hour >= 12) "PM" else "AM"
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(Locale.US, "%d:%02d %s", h12, minute, suffix)
    }

    private fun formatDuration(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return buildList {
            if (h > 0) add("$h hr")
            if (m > 0) add("$m min")
            if (s > 0 || isEmpty()) add("$s sec")
        }.joinToString(" ")
    }

    private class SimpleMathParser(private val input: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            pos++
            ch = if (pos < input.length) input[pos].code else -1
        }

        private fun eat(target: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == target) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val value = parseExpression()
            if (pos < input.length) throw IllegalArgumentException("Unexpected char: ${ch.toChar()}")
            return value
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+'.code) -> x + parseTerm()
                    eat('-'.code) -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    eat('*'.code) -> x * parseFactor()
                    eat('/'.code) -> x / parseFactor()
                    eat('%'.code) -> x % parseFactor()
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()

            var x: Double
            val startPos = pos
            if (eat('('.code)) {
                x = parseExpression()
                if (!eat(')'.code)) throw IllegalArgumentException("Missing closing parenthesis")
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = input.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("Unexpected token")
            }

            if (eat('^'.code)) x = x.pow(parseFactor())
            return x
        }
    }
}
