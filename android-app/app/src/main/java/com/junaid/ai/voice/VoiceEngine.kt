package com.junaid.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class VoiceState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING
}

/**
 * Modules 08, 09 & 27: Natural Voice Engine & Real-Time Conversation Turn-Taking.
 * Supports Hindi, Urdu, Hinglish, English, Arabic, adjustable speed, and barge-in interruption.
 */
class VoiceEngine(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRate = 1.0f
    private var activeLocale: Locale = Locale("en", "IN")

    private val _state = MutableStateFlow(VoiceState.IDLE)
    val state: StateFlow<VoiceState> = _state

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = activeLocale
                tts?.setSpeechRate(speechRate)
            }
        }
    }

    fun setLanguage(code: String) {
        activeLocale = when (code.lowercase()) {
            "hindi" -> Locale("hi", "IN")
            "hinglish" -> Locale("hi", "IN")
            "urdu" -> Locale("ur", "PK")
            "arabic" -> Locale("ar", "SA")
            "english" -> Locale.US
            else -> Locale("hi", "IN") // Auto: supports Hindi + English speech cleanly
        }
        if (ttsReady) {
            tts?.language = activeLocale
        }
    }

    fun setSpeed(rate: Float) {
        speechRate = rate.coerceIn(0.7f, 1.5f)
        if (ttsReady) {
            tts?.setSpeechRate(speechRate)
        }
    }

    fun startListening(
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        interruptSpeaking()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition service is unavailable on this device.")
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = VoiceState.LISTENING
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    _rmsDb.value = rmsdB.coerceIn(0f, 12f) / 12f
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.value = VoiceState.PROCESSING
                }

                override fun onError(error: Int) {
                    _state.value = VoiceState.IDLE
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK -> "Network connection needed for speech"
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that"
                        else -> "Speech recognition error ($error)"
                    }
                    onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    _partialTranscript.value = text
                    if (text.isNotBlank()) {
                        onFinalResult(text)
                    } else {
                        _state.value = VoiceState.IDLE
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) _partialTranscript.value = partial
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLocale.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        speechRecognizer?.startListening(intent)
    }

    fun speak(text: String, onFinished: () -> Unit = {}) {
        if (!ttsReady || text.isBlank()) {
            _state.value = VoiceState.IDLE
            onFinished()
            return
        }
        val clean = text.replace(Regex("[*_`#]"), "").trim()
        val hasDevanagari = Regex("[\\u0900-\\u097F]").containsMatchIn(clean)
        val hasArabic = Regex("[\\u0600-\\u06FF]").containsMatchIn(clean)
        val hasHinglish = Regex("\\b(haan|nahi|kya|kaise|karo|hoon|hai|aap|mera|theek|bilkul|abhi|yaar|chalo|bhai|accha|samajh|dunga|karna|chahiye)\\b", RegexOption.IGNORE_CASE).containsMatchIn(clean)
        val targetLocale = when {
            hasDevanagari || hasHinglish -> Locale("hi", "IN")
            hasArabic -> Locale("ur", "PK")
            else -> activeLocale
        }
        tts?.language = targetLocale
        val utteranceId = "junaid_${System.currentTimeMillis()}"
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                _state.value = VoiceState.SPEAKING
            }

            override fun onDone(id: String?) {
                _state.value = VoiceState.IDLE
                onFinished()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                _state.value = VoiceState.IDLE
                onFinished()
            }
        })
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun interruptSpeaking() {
        tts?.stop()
        if (_state.value == VoiceState.SPEAKING) {
            _state.value = VoiceState.IDLE
        }
    }

    fun stopAll() {
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        _rmsDb.value = 0f
        _state.value = VoiceState.IDLE
    }

    fun release() {
        stopAll()
        tts?.shutdown()
        tts = null
    }
}
