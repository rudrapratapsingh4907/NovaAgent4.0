package com.nova.agent.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.nova.agent.data.InputSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class VoiceManager(
    private val context: Context,
    private val onTranscriptReady: (transcript: String, source: InputSource) -> Unit,
    private val onVoiceError: (String) -> Unit,
    private val onWakePhraseOnly: () -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ttsInitialized = false
    private var currentSpeechRate = 1.0f

    private var activeSource: InputSource = InputSource.VOICE
    private var wakeModeEnabled = false
    private var wakePausedForTask = false
    private var listeningForWakePhrase = false
    private var pendingAfterSpeak: (() -> Unit)? = null
    private var restartRunnable: Runnable? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isWakeListening = MutableStateFlow(false)
    val isWakeListening: StateFlow<Boolean> = _isWakeListening.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val localeResult = engine.setLanguage(Locale.getDefault())
            if (localeResult == TextToSpeech.LANG_MISSING_DATA ||
                localeResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                engine.setLanguage(Locale("en", "IN"))
            }
            engine.setSpeechRate(currentSpeechRate)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    mainHandler.post {
                        val next = pendingAfterSpeak
                        pendingAfterSpeak = null
                        if (next != null) {
                            next()
                        } else if (wakeModeEnabled && !wakePausedForTask && !_isListening.value) {
                            scheduleWakeRestart(600L)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    pendingAfterSpeak = null
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    pendingAfterSpeak = null
                }
            })
            ttsInitialized = true
        }
    }

    fun setSpeechRate(rate: Float) {
        currentSpeechRate = rate.coerceIn(0.6f, 1.8f)
        if (ttsInitialized) {
            tts?.setSpeechRate(currentSpeechRate)
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        mainHandler.post {
            wakeModeEnabled = enabled
            cancelPendingRestart()
            if (enabled) {
                if (!wakePausedForTask && !_isListening.value && !_isSpeaking.value) {
                    startWakeListeningInternal()
                }
            } else {
                if (listeningForWakePhrase) {
                    stopRecognizerInternal()
                }
                _isWakeListening.value = false
            }
        }
    }

    fun setWakePausedForTask(paused: Boolean) {
        mainHandler.post {
            wakePausedForTask = paused
            if (paused) {
                cancelPendingRestart()
                if (listeningForWakePhrase) {
                    stopRecognizerInternal()
                }
                _isWakeListening.value = false
            } else if (wakeModeEnabled && !_isListening.value && !_isSpeaking.value) {
                scheduleWakeRestart(700L)
            }
        }
    }

    fun startListening(source: InputSource = InputSource.VOICE) {
        mainHandler.post {
            cancelPendingRestart()
            pendingAfterSpeak = null
            stopSpeakingInternal()
            activeSource = source
            listeningForWakePhrase = false
            _isWakeListening.value = false

            if (!hasMicPermission()) {
                onVoiceError("Microphone permission is needed to hear your voice.")
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onVoiceError("Speech recognition is not available on this device.")
                return@post
            }

            ensureRecognizer()
            _partialTranscript.value = ""
            _isListening.value = true
            runCatching {
                speechRecognizer?.startListening(buildRecognizerIntent())
            }.onFailure {
                _isListening.value = false
                onVoiceError("Could not start microphone listener.")
                if (wakeModeEnabled && !wakePausedForTask) scheduleWakeRestart(1800L)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            cancelPendingRestart()
            _isListening.value = false
            _rmsLevel.value = 0f
            listeningForWakePhrase = false
            _isWakeListening.value = false
            runCatching { speechRecognizer?.cancel() }
            if (wakeModeEnabled && !wakePausedForTask && !_isSpeaking.value) {
                scheduleWakeRestart(900L)
            }
        }
    }

    fun speak(rawText: String, queue: Boolean = false, onFinished: (() -> Unit)? = null) {
        if (!ttsInitialized) {
            onFinished?.invoke()
            return
        }
        val cleaned = rawText
            .replace(Regex("[*#`_~•]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) {
            onFinished?.invoke()
            return
        }

        mainHandler.post {
            cancelPendingRestart()
            if (listeningForWakePhrase) {
                runCatching { speechRecognizer?.cancel() }
                listeningForWakePhrase = false
                _isWakeListening.value = false
            }
            pendingAfterSpeak = onFinished
            val id = UUID.randomUUID().toString()
            tts?.setSpeechRate(currentSpeechRate)
            val mode = if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
            tts?.speak(cleaned, mode, null, id)
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            pendingAfterSpeak = null
            stopSpeakingInternal()
            if (wakeModeEnabled && !wakePausedForTask && !_isListening.value) {
                scheduleWakeRestart(800L)
            }
        }
    }

    fun release() {
        mainHandler.post {
            wakeModeEnabled = false
            cancelPendingRestart()
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            ttsInitialized = false
            _isListening.value = false
            _isWakeListening.value = false
            _isSpeaking.value = false
        }
    }

    private fun stopSpeakingInternal() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    private fun stopRecognizerInternal() {
        listeningForWakePhrase = false
        _isListening.value = false
        _isWakeListening.value = false
        _rmsLevel.value = 0f
        runCatching { speechRecognizer?.cancel() }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startWakeListeningInternal() {
        if (!wakeModeEnabled || wakePausedForTask || _isListening.value || _isSpeaking.value) return
        if (!hasMicPermission() || !SpeechRecognizer.isRecognitionAvailable(context)) {
            _isWakeListening.value = false
            return
        }

        ensureRecognizer()
        listeningForWakePhrase = true
        _isWakeListening.value = true
        _partialTranscript.value = ""
        runCatching {
            speechRecognizer?.startListening(buildRecognizerIntent())
        }.onFailure {
            listeningForWakePhrase = false
            _isWakeListening.value = false
            scheduleWakeRestart(2200L)
        }
    }

    private fun scheduleWakeRestart(delayMs: Long) {
        cancelPendingRestart()
        if (!wakeModeEnabled || wakePausedForTask) return
        val r = Runnable {
            if (wakeModeEnabled && !wakePausedForTask && !_isListening.value && !_isSpeaking.value) {
                startWakeListeningInternal()
            }
        }
        restartRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun cancelPendingRestart() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
    }

    private fun ensureRecognizer() {
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(createListener())
            }
        }
    }

    private fun buildRecognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 2)
    }

    private fun extractWakeCommand(transcript: String): WakeMatch {
        val clean = transcript.trim()
        val lower = clean.lowercase(Locale.getDefault())
        val wakeRegex = Regex(
            "\\b(hey|ok|okay|hi|hello|suno|aye|oy)?\\s*nova\\b[,.:\\s]*(.*)$",
            RegexOption.IGNORE_CASE
        )
        val match = wakeRegex.find(lower) ?: return WakeMatch(triggered = false, command = "")
        val hasPrefix = match.groupValues[1].isNotBlank()
        val startsWithNova = lower.startsWith("nova")
        if (!hasPrefix && !startsWithNova) {
            return WakeMatch(triggered = false, command = "")
        }
        val cmdStart = match.groups[2]?.range?.first ?: clean.length
        val command = if (cmdStart in 0..clean.length) clean.substring(cmdStart).trim() else ""
        return WakeMatch(triggered = true, command = command)
    }

    private data class WakeMatch(val triggered: Boolean, val command: String)

    private fun createListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!listeningForWakePhrase) {
                _isListening.value = true
            }
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (!listeningForWakePhrase) {
                _rmsLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _rmsLevel.value = 0f
            if (!listeningForWakePhrase) {
                _isListening.value = false
            }
        }

        override fun onError(error: Int) {
            _rmsLevel.value = 0f
            val wasWake = listeningForWakePhrase
            listeningForWakePhrase = false
            _isListening.value = false
            _isWakeListening.value = false

            if (wasWake) {
                val backoff = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 2600L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        wakeModeEnabled = false
                        onVoiceError("Microphone permission required for Hey Nova.")
                        return
                    }
                    else -> 850L
                }
                scheduleWakeRestart(backoff)
                return
            }

            val hint = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
                SpeechRecognizer.ERROR_CLIENT -> null
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Please allow microphone permission."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Voice recognition needs internet or offline speech pack."
                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Try speaking again."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microphone is busy, try again."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard."
                else -> "Voice input error."
            }
            if (hint != null) onVoiceError(hint)
            if (wakeModeEnabled && !wakePausedForTask) {
                scheduleWakeRestart(1200L)
            }
        }

        override fun onResults(results: Bundle?) {
            _rmsLevel.value = 0f
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val transcript = matches.firstOrNull()?.trim().orEmpty()
            val wasWake = listeningForWakePhrase
            listeningForWakePhrase = false
            _isListening.value = false
            _isWakeListening.value = false
            _partialTranscript.value = ""

            if (wasWake) {
                val wake = extractWakeCommand(transcript)
                if (wake.triggered) {
                    if (wake.command.isNotEmpty()) {
                        onTranscriptReady(wake.command, InputSource.WAKE)
                    } else {
                        onWakePhraseOnly()
                        speak("Haan, boliye?") {
                            startListening(InputSource.WAKE)
                        }
                    }
                } else {
                    scheduleWakeRestart(550L)
                }
                return
            }

            if (transcript.isNotEmpty()) {
                onTranscriptReady(transcript, activeSource)
            } else if (wakeModeEnabled && !wakePausedForTask) {
                scheduleWakeRestart(700L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (listeningForWakePhrase) return
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                _partialTranscript.value = partial
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
