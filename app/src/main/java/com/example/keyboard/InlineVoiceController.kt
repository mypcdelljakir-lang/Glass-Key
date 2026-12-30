package com.example.keyboard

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
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Callback interface driving the inline Voice Mode UI inside GlassKeyboardView.
 */
interface InlineVoiceListener {
    fun onVoiceStatusChanged(active: Boolean, statusText: String)
    fun onVoiceRmsChanged(normalizedLevel: Float)
    fun onVoiceFinalText(text: String)
    fun onVoicePermissionNeeded()
}

/**
 * Real on-device inline speech recognition controller backed by Android's SpeechRecognizer.
 * Emits "Speak now", "Listening...", live partial transcripts, and smooth audio RMS levels
 * (0f..1f) to animate the glowing yellow/orange voice button right inside the keyboard toolbar.
 */
class InlineVoiceController(
    private val context: Context,
    private val callback: InlineVoiceListener
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isListeningActive: Boolean = false
    private var lastPartialText: String = ""
    private val autoDismissRunnable = Runnable {
        if (!isListeningActive) {
            callback.onVoiceRmsChanged(0f)
            callback.onVoiceStatusChanged(active = false, statusText = "")
        }
    }

    val isListening: Boolean
        get() = isListeningActive

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun toggleListening() {
        if (isListeningActive) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        if (!hasRecordAudioPermission()) {
            callback.onVoicePermissionNeeded()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            callback.onVoiceStatusChanged(active = true, statusText = "Voice service unavailable")
            callback.onVoiceRmsChanged(0f)
            mainHandler.postDelayed(autoDismissRunnable, 1800L)
            return
        }

        mainHandler.post {
            try {
                destroyRecognizer()
                lastPartialText = ""
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListeningActive = true
                        callback.onVoiceStatusChanged(active = true, statusText = "Speak now")
                        callback.onVoiceRmsChanged(0.15f)
                    }

                    override fun onBeginningOfSpeech() {
                        isListeningActive = true
                        callback.onVoiceStatusChanged(active = true, statusText = "Listening...")
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        if (!isListeningActive) return
                        // Android typically emits RMS between -2 dB (silence) and ~10 dB (loud)
                        val normalized = ((rmsdB + 1.5f) / 10.5f).coerceIn(0f, 1f)
                        callback.onVoiceRmsChanged(normalized)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        callback.onVoiceRmsChanged(0.1f)
                        if (lastPartialText.isEmpty()) {
                            callback.onVoiceStatusChanged(active = true, statusText = "Listening...")
                        }
                    }

                    override fun onError(error: Int) {
                        val shouldCommitPartial = lastPartialText.isNotBlank() &&
                            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        if (shouldCommitPartial) {
                            val fallback = lastPartialText.trim()
                            lastPartialText = ""
                            finishImmediately()
                            callback.onVoiceFinalText(fallback)
                            return
                        }
                        isListeningActive = false
                        callback.onVoiceRmsChanged(0f)
                        val message = errorMessage(error)
                        callback.onVoiceStatusChanged(active = true, statusText = message)
                        mainHandler.postDelayed(autoDismissRunnable, 1500L)
                        destroyRecognizer()
                    }

                    override fun onResults(results: Bundle?) {
                        val best = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        val finalText = if (best.isNotEmpty()) best else lastPartialText.trim()
                        lastPartialText = ""
                        finishImmediately()
                        if (finalText.isNotEmpty()) {
                            callback.onVoiceFinalText(finalText)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotEmpty()) {
                            lastPartialText = partial
                            callback.onVoiceStatusChanged(active = true, statusText = partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }

                isListeningActive = true
                callback.onVoiceStatusChanged(active = true, statusText = "Speak now")
                callback.onVoiceRmsChanged(0.12f)
                sr.startListening(intent)
            } catch (_: Exception) {
                isListeningActive = false
                callback.onVoiceRmsChanged(0f)
                callback.onVoiceStatusChanged(active = true, statusText = "Mic busy — try again")
                mainHandler.postDelayed(autoDismissRunnable, 1500L)
            }
        }
    }

    fun stopListening() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        val pendingPartial = lastPartialText.trim()
        lastPartialText = ""
        mainHandler.post {
            try {
                recognizer?.stopListening()
            } catch (_: Exception) {
                // Ignore
            }
            if (pendingPartial.isNotEmpty()) {
                finishImmediately()
                callback.onVoiceFinalText(pendingPartial)
            } else {
                finishImmediately()
            }
        }
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        isListeningActive = false
        lastPartialText = ""
        destroyRecognizer()
    }

    private fun finishImmediately() {
        isListeningActive = false
        callback.onVoiceRmsChanged(0f)
        callback.onVoiceStatusChanged(active = false, statusText = "")
        destroyRecognizer()
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
            // Safe cleanup
        }
        recognizer = null
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow microphone access"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error"
        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy — try again"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
        else -> "Voice stopped"
    }
}
