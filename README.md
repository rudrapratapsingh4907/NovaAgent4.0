# Nova Agent — Android Voice & Text AI Agent

Nova Agent is a beginner-friendly native Android AI assistant built with **Kotlin** and **Jetpack Compose**. You can **talk to it** or **type to it**, and it will **perform real actions on your phone** and **speak its answers back**.

## Built APK Location
```
app/build/outputs/apk/debug/app-debug.apk
```

## How to Install on Your Android Phone (3 Easy Steps)
1. Copy `app-debug.apk` to your Android phone (via USB cable, Google Drive, or messaging it to yourself).
2. Tap `app-debug.apk` on your phone to install it. If Android asks, allow **Install unknown apps** for your file manager/browser.
3. Open **Nova Agent**! When you tap the microphone button the first time, tap **Allow** so it can hear your voice.

## Things You Can Try Immediately (No Setup Needed!)
Nova includes a **Built-in Mode** that works right away without any API key:
- **Apps:** `"Open YouTube"`, `"Open Camera"`, `"Open WhatsApp"`, `"Open Chrome"`
- **Flashlight:** `"Turn on flashlight"`, `"Flashlight off"`
- **Timers & Alarms:** `"Set a 5 minute timer"`, `"Set alarm for 7:30 AM"`
- **Calls & Messages:** `"Call 9876543210"`, `"WhatsApp Hi mom"`, `"Send SMS Hello"`
- **Notes & Tasks:** `"Add note: Buy milk"`, `"Show my notes"`, `"Mark done buy milk"`
- **Volume & Settings:** `"Volume 50%"`, `"Volume down"`, `"Mute"`, `"Open Wi-Fi settings"`
- **Search & Math:** `"Search Google for weather"`, `"Play lofi music on YouTube"`, `"Calculate 25 * 12"`
- **Phone Status:** `"What's my battery?"`, `"What time is it?"`
- **Fun:** `"Tell me a joke"`, `"Help"`

## Optional: Upgrade to Full Gemini AI Conversations
Want Nova to answer **any** question like ChatGPT/Gemini **and** automatically run phone actions from natural sentences?
1. Visit [Google AI Studio](https://aistudio.google.com/) and create a **free Gemini API key**.
2. Open **Nova Agent** → tap the **Settings (gear icon)** in the top right.
3. Paste your key into **Gemini API Key** and tap **Save**.
4. The status dot at the top turns green and shows **Gemini AI Mode**!

## How to Rebuild from Source
You can open the `NovaAgent` folder in **Android Studio**, or build from a terminal:
```bash
cd NovaAgent
gradle assembleDebug
```

## Project Structure
- `app/src/main/java/com/nova/agent/MainActivity.kt` — App entry point & microphone permission handling
- `app/src/main/java/com/nova/agent/voice/VoiceManager.kt` — Speech-to-Text (`SpeechRecognizer`) & Text-to-Speech (`TextToSpeech`)
- `app/src/main/java/com/nova/agent/agent/ActionExecutor.kt` — Real Android actions (apps, flashlight, alarms, timers, calls, SMS, WhatsApp, volume, settings, notes, battery, math)
- `app/src/main/java/com/nova/agent/agent/LocalAgentBrain.kt` — Instant offline command parser (no API key required)
- `app/src/main/java/com/nova/agent/agent/GeminiAgentClient.kt` — Gemini REST API client with multi-turn function calling
- `app/src/main/java/com/nova/agent/ui/` — Modern dark Material 3 Compose UI (`AgentScreen`, `NotesSheet`, `SettingsSheet`, `AgentViewModel`)
