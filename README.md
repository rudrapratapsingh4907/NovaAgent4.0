# Nova Agent — Autonomous Background Voice & Screen-Control AI Agent

Nova Agent is a native Android AI assistant built with **Kotlin** and **Jetpack Compose**. You can talk to it from **inside the app OR from the background over any app**, and it can **see your current screen, explain what's on it, and perform real multi-step actions inside any app**.

## Built APK Location
```
app/build/outputs/apk/debug/app-debug.apk
```

## What's New: Autonomous Screen Control & Background Voice
- **See & Control Any App (`NovaAccessibilityService`)** — Reads the live UI hierarchy (and optional JPEG screenshots on Android 11+ with Gemini Vision) to tap buttons, type into search/message fields, scroll, swipe, press Back/Home, and open notifications/recents in any app.
- **Multi-Step Autonomous Agent Loop (`GeminiAgentClient`)** — Instead of stopping after launching an app, Nova keeps reading the updated screen after each action and takes the next step until your goal is done (up to a configurable step limit, with Stop/Cancel anytime).
- **Floating Voice Orb & Status Pill (`NovaOverlayService`)** — A draggable bubble that stays over every app so you can talk to Nova without opening the chat screen, see live step progress, and approve/cancel sensitive actions.
- **Background `"Hey Nova"` Wake Mode (`VoiceManager`)** — Optional hands-free background listening loop with notification controls (`Speak`, `Wake: ON/OFF`, `Close`).
- **Safety Confirmations** — For risky actions (payments, purchases, deleting important data), Nova pauses and asks **Yes / No** before continuing.
- **English & Hinglish Offline Commands (`LocalAgentBrain`)** — Works immediately without an API key for screen reading (`"Screen pe kya hai?"`), scrolling, tapping visible text, typing, navigation, chained YouTube search & play, apps, flashlight, timers, alarms, volume, notes, and status.

## Quick Setup on Your Android Phone
1. Install `app-debug.apk` and open **Nova Agent**.
2. Tap **Enable Screen Control** → turn on **Nova Agent Screen Control** in Android **Accessibility** settings.
3. Tap **Allow Floating Orb** → grant **Display over other apps**.
4. Open **Settings (gear icon)**:
   - Paste your free **Gemini API key** from [Google AI Studio](https://aistudio.google.com/) for full multi-step AI control across any app.
   - Toggle **Floating Voice Bubble** ON to use Nova over any app.
   - Optionally toggle **Hands-free "Hey Nova" Wake** and **Screen Vision (Screenshots)**.

## Things You Can Try
- **Screen Reading:** `"Screen pe kya hai?"`, `"What's on my screen?"`
- **Multi-Step App Tasks (with Gemini key + Screen Control):** `"YouTube kholo aur Arijit Singh ka song chalao"`, `"Chrome me weather search karke batao"`, `"Settings me dark mode on karo"`
- **Direct Screen Control (Offline):** `"Scroll down"`, `"Tap Settings"`, `"Type hello and search"`, `"Back"`, `"Home"`
- **Apps & Utilities:** `"WhatsApp kholo"`, `"Flashlight on/off"`, `"Set a 5 minute timer"`, `"Volume badhao"`, `"Add note: Buy milk"`, `"What's my battery?"`

## How to Rebuild from Source
```bash
gradle assembleDebug
```

## Project Structure
- `app/src/main/java/com/nova/agent/NovaApplication.kt` — App class hosting shared `AgentController`
- `app/src/main/java/com/nova/agent/MainActivity.kt` — Entry point & permission launchers (mic, notifications, accessibility, overlay)
- `app/src/main/java/com/nova/agent/accessibility/NovaAccessibilityService.kt` — Screen reading, screenshots, click/long-press/type/scroll/swipe/global navigation
- `app/src/main/java/com/nova/agent/accessibility/ScreenSnapshotBuilder.kt` — Compact indexed UI tree serializer for the AI agent
- `app/src/main/java/com/nova/agent/service/NovaOverlayService.kt` — Foreground service with floating voice orb, live task pill, Yes/No confirmation, and notification controls
- `app/src/main/java/com/nova/agent/agent/AgentController.kt` — Shared controller synchronizing chat UI, overlay, wake word, and task execution
- `app/src/main/java/com/nova/agent/agent/GeminiAgentClient.kt` — Multi-step autonomous Gemini function-calling + vision loop
- `app/src/main/java/com/nova/agent/agent/ActionExecutor.kt` — Device actions + Accessibility UI automation tools
- `app/src/main/java/com/nova/agent/agent/LocalAgentBrain.kt` — Instant offline English/Hinglish command parser + chained YouTube search/play
- `app/src/main/java/com/nova/agent/voice/VoiceManager.kt` — STT/TTS with background `"Hey Nova"` wake loop
- `app/src/main/java/com/nova/agent/ui/` — Material 3 Compose UI (`AgentScreen`, `SettingsSheet`, `NotesSheet`, `AgentViewModel`)
