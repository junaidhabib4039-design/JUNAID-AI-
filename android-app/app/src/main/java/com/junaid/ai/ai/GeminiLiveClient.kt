package com.junaid.ai.ai

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Modules 08 & 09: Real-Time Bidirectional Voice-to-Voice Client (My Voice <-> AI Voice).
 * Streams 16kHz PCM microphone input to Gemini Live WebSocket and plays back 24kHz PCM AI voice via AudioTrack.
 */
class GeminiLiveClient(private val vault: SecureVault) {

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordJob: Job? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private val _aiSpeaking = MutableStateFlow(false)
    val aiSpeaking: StateFlow<Boolean> = _aiSpeaking

    private val _liveUserText = MutableStateFlow("")
    val liveUserText: StateFlow<String> = _liveUserText

    private val _liveAiText = MutableStateFlow("")
    val liveAiText: StateFlow<String> = _liveAiText

    @SuppressLint("MissingPermission")
    fun startSession(
        scope: CoroutineScope,
        systemInstruction: String,
        voiceName: String = "Zephyr",
        onError: (String) -> Unit
    ) {
        stopSession()
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            onError("Gemini API key is not configured in Settings.")
            return
        }

        val wsUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"

        initAudioOutput()

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setup = JSONObject().apply {
                    put(
                        "setup",
                        JSONObject().apply {
                            put("model", "models/gemini-2.5-flash-native-audio-preview-12-2025")
                            put(
                                "generationConfig",
                                JSONObject().apply {
                                    put("responseModalities", JSONArray().put("AUDIO"))
                                    put(
                                        "speechConfig",
                                        JSONObject().put(
                                            "voiceConfig",
                                            JSONObject().put(
                                                "prebuiltVoiceConfig",
                                                JSONObject().put("voiceName", voiceName)
                                            )
                                        )
                                    )
                                }
                            )
                            put(
                                "systemInstruction",
                                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                            )
                            put("inputAudioTranscription", JSONObject())
                            put("outputAudioTranscription", JSONObject())
                        }
                    )
                }
                ws.send(setup.toString())
                _isConnected.value = true
                startMicCapture(scope, ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    val sc = obj.optJSONObject("serverContent") ?: return
                    if (sc.optBoolean("interrupted", false)) {
                        audioTrack?.pause()
                        audioTrack?.flush()
                        audioTrack?.play()
                        _aiSpeaking.value = false
                    }
                    sc.optJSONObject("inputTranscription")?.optString("text")?.let { t ->
                        if (t.isNotBlank()) _liveUserText.value = (_liveUserText.value + " " + t).trim()
                    }
                    sc.optJSONObject("outputTranscription")?.optString("text")?.let { t ->
                        if (t.isNotBlank()) _liveAiText.value = _liveAiText.value + t
                    }
                    val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val dataB64 = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
                            if (!dataB64.isNullOrBlank()) {
                                _aiSpeaking.value = true
                                val pcm = Base64.decode(dataB64, Base64.DEFAULT)
                                audioTrack?.write(pcm, 0, pcm.size)
                            }
                        }
                    }
                    if (sc.optBoolean("turnComplete", false)) {
                        _aiSpeaking.value = false
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                _isConnected.value = false
                onError(t.message ?: "Live voice WebSocket error")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                _isConnected.value = false
                _aiSpeaking.value = false
            }
        })
    }

    private fun initAudioOutput() {
        val minBuf = AudioTrack.getMinBufferSize(
            24000,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(24000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack?.play()
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(scope: CoroutineScope, ws: WebSocket) {
        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        audioRecord?.startRecording()
        recordJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(2048)
            while (isActive && _isConnected.value) {
                val read = audioRecord?.read(buf, 0, buf.size) ?: -1
                if (read > 0) {
                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val payload = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject().put("mimeType", "audio/pcm;rate=16000").put("data", b64)
                        )
                    )
                    ws.send(payload.toString())
                }
            }
        }
    }

    fun sendVideoFrame(base64Jpeg: String) {
        val ws = webSocket ?: return
        if (!_isConnected.value || base64Jpeg.isBlank()) return
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject().put("mimeType", "image/jpeg").put("data", base64Jpeg)
            )
        )
        ws.send(payload.toString())
    }

    fun sendTextPrompt(text: String) {
        val ws = webSocket ?: return
        if (!_isConnected.value || text.isBlank()) return
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text)
        )
        ws.send(payload.toString())
    }

    fun stopSession() {
        recordJob?.cancel()
        recordJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        audioTrack = null
        runCatching { webSocket?.close(1000, "User ended voice") }
        webSocket = null
        _isConnected.value = false
        _aiSpeaking.value = false
    }
}
