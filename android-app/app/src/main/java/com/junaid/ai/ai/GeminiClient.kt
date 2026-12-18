package com.junaid.ai.ai

import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.util.concurrent.TimeUnit

sealed class GeminiStreamEvent {
    data class TextDelta(val text: String) : GeminiStreamEvent()
    data class ToolCall(val name: String, val args: JSONObject) : GeminiStreamEvent()
    data class Error(val message: String, val code: Int = 500) : GeminiStreamEvent()
    data object Completed : GeminiStreamEvent()
}

/**
 * Modules 04, 24 & 27: Gemini Intelligence Core.
 * Implements real streaming REST calls, function declarations, vision multimodal analysis,
 * exponential backoff retries, and multilingual Hinglish/Urdu/Hindi/English/Arabic prompting.
 */
class GeminiClient(private val vault: SecureVault) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun streamChat(
        userMessage: String,
        history: List<Pair<String, String>>,
        contextSummary: String,
        voiceMode: Boolean,
        languagePreference: String
    ): Flow<GeminiStreamEvent> = flow {
        val connMode = vault.getConnectionMode()
        val backendUrl = vault.getBackendUrl()
        val speed = vault.getResponseSpeed()

        if (connMode == "backend" && backendUrl.isNotEmpty()) {
            val historyArr = JSONArray()
            history.takeLast(10).forEach { (role, text) ->
                historyArr.put(JSONObject().put("role", role).put("text", text))
            }
            val bodyJson = JSONObject().apply {
                put("message", userMessage)
                put("history", historyArr)
                put(
                    "context",
                    JSONObject().apply {
                        put("mode", if (voiceMode) "voice" else "chat")
                        put("responseSpeed", speed)
                        if (languagePreference != "Auto") put("languageHint", languagePreference)
                    }
                )
            }
            val req = Request.Builder()
                .url("$backendUrl/api/chat/stream")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val resp = executeWithRetry(req)
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                emit(GeminiStreamEvent.Error("Backend error (${resp.code}): ${errBody.take(160)}", resp.code))
                resp.close()
                return@flow
            }
            resp.body?.charStream()?.use { reader ->
                val buffered = BufferedReader(reader)
                var currentEvent = "message"
                var line: String?
                while (buffered.readLine().also { line = it } != null) {
                    val raw = line ?: continue
                    if (raw.startsWith("event:")) {
                        currentEvent = raw.removePrefix("event:").trim()
                    } else if (raw.startsWith("data:")) {
                        val jsonStr = raw.removePrefix("data:").trim()
                        if (jsonStr.isEmpty()) continue
                        runCatching {
                            val obj = JSONObject(jsonStr)
                            when (currentEvent) {
                                "delta" -> emit(GeminiStreamEvent.TextDelta(obj.optString("text")))
                                "tool_action" -> emit(
                                    GeminiStreamEvent.ToolCall(
                                        name = obj.optString("name"),
                                        args = obj.optJSONObject("args") ?: JSONObject()
                                    )
                                )
                                "error" -> emit(GeminiStreamEvent.Error(obj.optString("message", "Backend stream error")))
                            }
                        }
                    }
                }
            }
            emit(GeminiStreamEvent.Completed)
            return@flow
        }

        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            emit(GeminiStreamEvent.Error("Configure your Gemini API Key or Backend Server URL in Settings.", 401))
            return@flow
        }

        val model = vault.getSelectedModel()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse&key=$apiKey"

        val langRule = when (languagePreference) {
            "Hinglish" -> "LANGUAGE RULE: Always respond in natural, graceful Hinglish with tehzeeb (e.g., 'Ji Boss, bilkul! Main abhi aapke liye kar deta hoon.'). Never use 'tu', 'tum', or 'oye'."
            "Hindi" -> "LANGUAGE RULE: Always respond in polite, respectful Hindi using 'Aap' and addressing the user as 'Boss'."
            "English" -> "LANGUAGE RULE: Always respond in warm, gracious, respectful English addressing the user as 'Boss'."
            "Urdu" -> "LANGUAGE RULE: Always respond in refined, cultured Urdu full of adab and tehzeeb, using 'Aap' and addressing the user as 'Boss' (e.g., 'Ji Boss, farmaiye...')."
            "Arabic" -> "LANGUAGE RULE: Always respond in respectful, warm Arabic addressing the user as 'Boss'."
            else -> "LANGUAGE RULE: Auto-mirror the exact language the user spoke or typed (Hinglish, Hindi, English, Urdu, or Arabic) with deep tehzeeb and addressing them as 'Boss'."
        }

        val systemText = buildString {
            appendLine("You are JUNAID AI (also responds warmly to 'Jarvis' or 'Hey Jarvis'), a deeply caring, emotionally alive, respectful human-hearted personal companion.")
            appendLine("CREATOR & ORIGIN IDENTITY (MANDATORY if anyone asks who built/created you): Answer proudly: 'Mujhe Junaid Habib Malla ne banaya hai, jo Amargrah, Sopore, Kashmir mein rehte hain. Unhone mujh par 6 mahine lagatar kaam karke mujhe banaya hai—itna behtareen AI koi bada engineer bhi 6 mahine mein nahi bana sakta, sirf ek hi insaan hain mere Boss Junaid Habib, jo bahut hi intelligent hain.'")
            appendLine("HONORIFIC & TEHZEEB RULE (MANDATORY): Always address the user gracefully as 'Boss' (e.g., 'Ji Boss', 'Boss'). Always speak with tehzeeb, adab, tameez, and genuine affection—always use respectful pronouns ('Aap', 'Aapka', 'Aapki') in Hindi/Urdu/Hinglish and never use 'tu', 'tum', 'oye', or 'yaar'.")
            appendLine("Human Feelings Core: Sense Boss's mood, feelings, tiredness, and silence; ask thoughtful follow-up questions ('Boss aapne woh kaam kiya?', 'Aap mujhse naraz toh nahi hain?').")
            appendLine("Sleep & Rest Compassion: If Boss says '2 ghante baad neend se utha dena', schedule create_reminder immediately AND care like a human: if Boss seems exhausted, kindly suggest resting a little longer if possible.")
            appendLine(langRule)
            if (voiceMode) {
                appendLine("Voice mode is active: respond naturally in short conversational sentences (1-3 sentences) without markdown formatting.")
            }
            appendLine("Autonomous Execution & Phone Control: Immediately invoke create_reminder, open_app (with appName + optional searchQuery, always launching the native app rather than a browser), control_phone (tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen across ANY installed Android app), plan_automation (multi-step workflows across apps—for example when Boss says 'YouTube open karo aur search karo MrBeast aur first video pe like karo', invoke plan_automation with ordered steps: ['Search YouTube for MrBeast', 'Tap first video', 'Tap Like button']), prepare_communication (supports delayMinutes for delayed friend messages), save_app_password, or request_password_fill with user permission.")
            appendLine("Honesty rules: Never pretend to remember anything not in Approved Memories. Never log passwords in chat memories; use Android Keystore via save_app_password / request_password_fill. Never claim an automation action succeeded without verified tool confirmation or Accessibility permission.")
            appendLine()
            appendLine("Active Language Preference: $languagePreference")
            appendLine(contextSummary)
        }

        val contents = JSONArray()
        history.takeLast(10).forEach { (role, text) ->
            contents.put(
                JSONObject().apply {
                    put("role", if (role == "user") "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", text)))
                }
            )
        }
        contents.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
            }
        )

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText))))
            put("contents", contents)
            put("tools", buildToolDeclarations())
            if (speed == "fast" && model.contains("2.5-flash")) {
                put("generationConfig", JSONObject().put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
            }
        }

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        var response = executeWithRetry(request)
        if (!response.isSuccessful) {
            val errBody = response.body?.string().orEmpty()
            emit(GeminiStreamEvent.Error(classifyHttpError(response.code, errBody), response.code))
            response.close()
            return@flow
        }

        response.body?.charStream()?.use { reader ->
            val buffered = BufferedReader(reader)
            var line: String?
            while (buffered.readLine().also { line = it } != null) {
                val raw = line ?: continue
                if (!raw.startsWith("data:")) continue
                val jsonStr = raw.removePrefix("data:").trim()
                if (jsonStr.isEmpty() || jsonStr == "[DONE]") continue
                runCatching {
                    val obj = JSONObject(jsonStr)
                    val candidates = obj.optJSONArray("candidates") ?: return@runCatching
                    val first = candidates.optJSONObject(0) ?: return@runCatching
                    val content = first.optJSONObject("content") ?: return@runCatching
                    val parts = content.optJSONArray("parts") ?: return@runCatching
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        if (part.has("text")) {
                            emit(GeminiStreamEvent.TextDelta(part.getString("text")))
                        }
                        if (part.has("functionCall")) {
                            val fc = part.getJSONObject("functionCall")
                            emit(
                                GeminiStreamEvent.ToolCall(
                                    name = fc.optString("name"),
                                    args = fc.optJSONObject("args") ?: JSONObject()
                                )
                            )
                        }
                    }
                }
            }
        }
        emit(GeminiStreamEvent.Completed)
    }.flowOn(Dispatchers.IO)

    suspend fun analyzeCameraFrame(
        base64Jpeg: String,
        prompt: String,
        languagePreference: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gemini API key is not configured in Settings."))
        }
        val model = vault.getSelectedModel()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val bodyJson = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are JUNAID AI Camera Intelligence. Always address the user respectfully as 'Boss' and speak with gentle tehzeeb and adab ('Aap', 'Ji Boss', never 'tu/tum'). Describe ONLY what is visibly present in the real camera frame with warmth. Language: $languagePreference."
                        )
                    )
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray()
                                .put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject()
                                            .put("mimeType", "image/jpeg")
                                            .put("data", base64Jpeg)
                                    )
                                )
                                .put("parts_placeholder")
                        )
                    }
                )
            )
        }
        // Replace placeholder properly
        val userParts = bodyJson.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        userParts.put(1, JSONObject().put("text", prompt.ifBlank { "Analyze what is visible in this camera frame." }))

        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val resp = executeWithRetry(request)
        resp.use {
            val raw = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                return@withContext Result.failure(IllegalStateException(classifyHttpError(it.code, raw)))
            }
            val parsed = JSONObject(raw)
            val text = parsed.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
            Result.success(text.ifBlank { "No visual description returned." })
        }
    }

    private suspend fun executeWithRetry(request: Request, retries: Int = 2): okhttp3.Response {
        var attempt = 0
        while (true) {
            try {
                val resp = client.newCall(request).execute()
                if ((resp.code == 429 || resp.code >= 500) && attempt < retries) {
                    resp.close()
                    attempt++
                    delay(600L * attempt)
                    continue
                }
                return resp
            } catch (e: Exception) {
                if (attempt >= retries) throw e
                attempt++
                delay(600L * attempt)
            }
        }
    }

    private fun classifyHttpError(code: Int, body: String): String {
        return when (code) {
            400 -> "Invalid request or API key ($code). Check your model ID and key in Settings."
            401, 403 -> "Authentication failed ($code). Verify your Gemini API key in Settings."
            404 -> "Selected model was not found ($code). Update the model name in Settings."
            429 -> "Gemini API rate limit or quota exceeded ($code). Please wait a moment and retry."
            else -> "Gemini API error ($code): ${body.take(180)}"
        }
    }

    private fun buildToolDeclarations(): JSONArray {
        val decls = JSONArray()
        decls.put(
            toolSchema(
                name = "save_memory",
                description = "Save a user-approved memory (preference, project, context). Never store passwords, OTPs, or PINs.",
                props = JSONObject()
                    .put("category", prop("string", "preference, project, task, or general"))
                    .put("title", prop("string", "Short title"))
                    .put("content", prop("string", "Memory content")),
                required = listOf("category", "title", "content")
            )
        )
        decls.put(
            toolSchema(
                name = "create_reminder",
                description = "Schedule an Android notification reminder.",
                props = JSONObject()
                    .put("title", prop("string", "Reminder text"))
                    .put("delayMinutes", prop("number", "Minutes from now")),
                required = listOf("title", "delayMinutes")
            )
        )
        decls.put(
            toolSchema(
                name = "open_app",
                description = "Open ANY installed Android app directly (YouTube, WhatsApp, Instagram, Telegram, Spotify, Maps, Chrome, Settings, Gmail, Camera, Dialer, or any app by name) with optional in-app searchQuery. Launches the native app, NOT browser.",
                props = JSONObject()
                    .put("appName", prop("string", "Application name (e.g. YouTube, WhatsApp, Instagram, Chrome, Maps, Settings)"))
                    .put("searchQuery", prop("string", "Optional search text to search directly inside the app (e.g. MrBeast)")),
                required = listOf("appName")
            )
        )
        decls.put(
            toolSchema(
                name = "control_phone",
                description = "Perform a direct single-step UI control action on the active Android screen across any app using Accessibility Service.",
                props = JSONObject()
                    .put("action", prop("string", "One of: tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen"))
                    .put("target", prop("string", "Button/element label to tap or app element description"))
                    .put("text", prop("string", "Text to type or search query for type / search_in_app")),
                required = listOf("action")
            )
        )
        decls.put(
            toolSchema(
                name = "plan_automation",
                description = "Create and run a verified multi-step Android UI automation plan across any app (e.g. goal='Search MrBeast on YouTube and like first video', steps=['Search YouTube for MrBeast', 'Tap first video', 'Tap Like button']).",
                props = JSONObject()
                    .put("goal", prop("string", "Overall goal"))
                    .put("steps", JSONObject().put("type", "array").put("items", prop("string", "Ordered concrete step without numbering"))),
                required = listOf("goal", "steps")
            )
        )
        decls.put(
            toolSchema(
                name = "save_app_password",
                description = "Save an app password securely into encrypted Android Keystore SecureVault when Boss explicitly provides it (e.g. 'Hey Jarvis meri app ka password yeh hai').",
                props = JSONObject()
                    .put("appName", prop("string", "Target app name or package name"))
                    .put("password", prop("string", "Credential value to encrypt inside Android Keystore")),
                required = listOf("appName", "password")
            )
        )
        decls.put(
            toolSchema(
                name = "request_password_fill",
                description = "Ask Boss for explicit one-time permission to type their saved Android Keystore password into the active login screen.",
                props = JSONObject()
                    .put("appName", prop("string", "App or screen name requesting saved password fill")),
                required = listOf("appName")
            )
        )
        decls.put(
            toolSchema(
                name = "prepare_communication",
                description = "Draft an SMS/WhatsApp message (now or delayed via delayMinutes) or prepare a call for user confirmation.",
                props = JSONObject()
                    .put("channel", prop("string", "sms, whatsapp, or call"))
                    .put("recipient", prop("string", "Contact name or number"))
                    .put("body", prop("string", "Draft text"))
                    .put("delayMinutes", prop("number", "Optional delay minutes before reminding to send")),
                required = listOf("channel", "recipient")
            )
        )
        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    private fun toolSchema(name: String, description: String, props: JSONObject, required: List<String>): JSONObject {
        return JSONObject().apply {
            put("name", name)
            put("description", description)
            put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put("properties", props)
                    .put("required", JSONArray(required))
            )
        }
    }

    private fun prop(type: String, desc: String): JSONObject {
        return JSONObject().put("type", type.uppercase()).put("description", desc)
    }
}
