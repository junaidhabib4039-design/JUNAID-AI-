package com.junaid.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.junaid.ai.ai.GeminiClient
import com.junaid.ai.ai.GeminiLiveClient
import com.junaid.ai.ai.GeminiStreamEvent
import com.junaid.ai.automation.AppControlManager
import com.junaid.ai.automation.ExecutionPlan
import com.junaid.ai.automation.TaskPlannerEngine
import com.junaid.ai.data.local.ChatMessageEntity
import com.junaid.ai.data.local.JunaidDatabase
import com.junaid.ai.data.local.ProductivityEntity
import com.junaid.ai.data.local.ReminderEntity
import com.junaid.ai.data.repository.MemoryAndLearningRepository
import com.junaid.ai.integrations.DeviceActionsManager
import com.junaid.ai.security.SecureVault
import com.junaid.ai.service.JunaidVoiceService
import com.junaid.ai.ui.components.OrbStatus
import com.junaid.ai.voice.VoiceEngine
import com.junaid.ai.voice.VoiceState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

data class PendingCommConfirmation(
    val channel: String,
    val recipient: String,
    val resolvedNumber: String,
    val body: String
)

data class PendingPasswordFill(
    val packageName: String,
    val appLabel: String,
    val username: String
)

class JunaidViewModel(application: Application) : AndroidViewModel(application) {

    val vault = SecureVault(application)
    private val db = JunaidDatabase.getInstance(application)
    private val memoryRepo = MemoryAndLearningRepository(db)
    private val gemini = GeminiClient(vault)
    val liveVoiceClient = GeminiLiveClient(vault)
    val voiceEngine = VoiceEngine(application)
    val appControl = AppControlManager(application)
    val deviceActions = DeviceActionsManager(application)
    val planner = TaskPlannerEngine(appControl)

    val memories = memoryRepo.observeMemories().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val preferences = memoryRepo.observePreferences().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val reminders = db.reminderDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val productivity = db.productivityDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val chatMessages = db.chatDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val activePlan: StateFlow<ExecutionPlan?> = planner.activePlan

    private val _continuousLoop = MutableStateFlow(true)
    val continuousLoop: StateFlow<Boolean> = _continuousLoop

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply

    private val _selectedLanguage = MutableStateFlow("Auto")
    val selectedLanguage: StateFlow<String> = _selectedLanguage

    private val _speechSpeed = MutableStateFlow(1.0f)
    val speechSpeed: StateFlow<Float> = _speechSpeed

    private val _pendingComm = MutableStateFlow<PendingCommConfirmation?>(null)
    val pendingComm: StateFlow<PendingCommConfirmation?> = _pendingComm

    private val _pendingPasswordFill = MutableStateFlow<PendingPasswordFill?>(null)
    val pendingPasswordFill: StateFlow<PendingPasswordFill?> = _pendingPasswordFill

    private val _visionResult = MutableStateFlow("")
    val visionResult: StateFlow<String> = _visionResult

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage

    private val _isThinking = MutableStateFlow(false)

    val orbStatus: StateFlow<OrbStatus> = combine(
        voiceEngine.state,
        _isThinking,
        planner.activePlan
    ) { vState, thinking, plan ->
        when {
            plan?.isRunning == true -> OrbStatus.ACTING
            thinking -> OrbStatus.THINKING
            vState == VoiceState.LISTENING -> OrbStatus.LISTENING
            vState == VoiceState.SPEAKING -> OrbStatus.SPEAKING
            else -> OrbStatus.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, OrbStatus.IDLE)

    private var activeStreamJob: Job? = null

    fun setLanguage(lang: String) {
        _selectedLanguage.value = lang
        voiceEngine.setLanguage(lang)
        viewModelScope.launch {
            memoryRepo.upsertPreference("preferred_language", lang, "user")
        }
    }

    fun setVoiceSpeed(rate: Float) {
        _speechSpeed.value = rate
        voiceEngine.setSpeed(rate)
    }

    fun sendChat(text: String, speakReply: Boolean = false) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        activeStreamJob?.cancel()
        activeStreamJob = viewModelScope.launch {
            db.chatDao().insert(ChatMessageEntity(role = "user", text = trimmed))
            _isThinking.value = true
            _streamingReply.value = ""
            _statusMessage.value = null

            val history = db.chatDao().getRecent(14).reversed().map { it.role to it.text }
            val summary = memoryRepo.buildContextSummary()
            val accumulated = StringBuilder()
            val toolNotes = mutableListOf<String>()

            gemini.streamChat(
                userMessage = trimmed,
                history = history,
                contextSummary = summary,
                voiceMode = speakReply,
                languagePreference = _selectedLanguage.value
            ).collect { ev ->
                when (ev) {
                    is GeminiStreamEvent.TextDelta -> {
                        accumulated.append(ev.text)
                        _streamingReply.value = accumulated.toString()
                    }
                    is GeminiStreamEvent.ToolCall -> {
                        handleToolCall(ev.name, ev.args, toolNotes)
                    }
                    is GeminiStreamEvent.Error -> {
                        _statusMessage.value = ev.message
                    }
                    GeminiStreamEvent.Completed -> Unit
                }
            }

            _isThinking.value = false
            val finalReply = accumulated.toString().ifBlank {
                if (toolNotes.isNotEmpty()) toolNotes.joinToString("\n")
                else _statusMessage.value ?: "No response received."
            }
            db.chatDao().insert(
                ChatMessageEntity(
                    role = "assistant",
                    text = finalReply,
                    toolSummary = toolNotes.joinToString(" · ")
                )
            )
            _streamingReply.value = ""

            if (speakReply && finalReply.isNotBlank()) {
                voiceEngine.speak(finalReply) {
                    if (_continuousLoop.value) {
                        startVoiceTurn()
                    }
                }
            }
        }
    }

    private suspend fun handleToolCall(name: String, args: JSONObject, notes: MutableList<String>) {
        when (name) {
            "save_memory" -> {
                val res = memoryRepo.saveApprovedMemory(
                    category = args.optString("category", "general"),
                    title = args.optString("title"),
                    content = args.optString("content")
                )
                notes.add(if (res.isSuccess) "Saved memory" else res.exceptionOrNull()?.message ?: "Memory blocked")
            }
            "create_reminder" -> {
                val title = args.optString("title", "Reminder")
                val mins = args.optDouble("delayMinutes", 5.0).coerceAtLeast(1.0)
                val triggerAt = System.currentTimeMillis() + (mins * 60_000).toLong()
                val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
                deviceActions.scheduleReminderAlarm(id, title, triggerAt)
                notes.add("Scheduled reminder in ${mins.toInt()}m")
            }
            "open_app" -> {
                val app = args.optString("appName")
                val searchQuery = args.optString("searchQuery").trim().ifBlank { null }
                val ok = appControl.openAppByName(app, searchQuery)
                val label = if (searchQuery != null) "$app ($searchQuery)" else app
                notes.add(if (ok) "Opened native app: $label" else "Could not find installed app: $app")
            }
            "control_phone" -> {
                val action = args.optString("action").lowercase().trim()
                val target = args.optString("target").trim()
                val text = args.optString("text").trim()
                val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
                if (svc == null) {
                    appControl.openAccessibilitySettings()
                    _statusMessage.value = "Boss, enable 'JUNAID AI Screen Automation' in Accessibility Settings so I can tap, type, scroll & control apps."
                    notes.add("Accessibility permission needed — opened Settings")
                } else {
                    val ok = when (action) {
                        "tap" -> svc.tapByLabel(target.ifBlank { text })
                        "type" -> svc.typeTextIntoEditable(text.ifBlank { target })
                        "search_in_app" -> svc.searchInActiveApp(text.ifBlank { target })
                        "scroll_down" -> svc.scrollScreen(forward = true)
                        "scroll_up" -> svc.scrollScreen(forward = false)
                        "back" -> svc.goBack()
                        "home" -> svc.goHome()
                        "recents" -> svc.openRecents()
                        "notifications" -> svc.openNotifications()
                        "analyze_screen" -> {
                            val summary = svc.analyzeScreenReadable()
                            _statusMessage.value = summary
                            true
                        }
                        else -> false
                    }
                    notes.add(if (ok) "Phone control executed: $action" else "Could not execute $action on active screen")
                }
            }
            "plan_automation", "create_task_plan" -> {
                val goal = args.optString("goal", "Device task")
                val arr = args.optJSONArray("steps")
                val steps = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) add(arr.optString(i))
                    }
                }
                planner.createPlan(goal, steps)
                executePlan()
                notes.add("Executing ${steps.size}-step automation plan")
            }
            "request_password_fill" -> {
                val appLabel = args.optString("appName", "current app")
                val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
                if (svc == null) {
                    _statusMessage.value = "Enable JUNAID AI Accessibility Service in Settings first."
                    notes.add("Accessibility permission needed")
                } else if (!svc.hasPasswordFieldOnScreen()) {
                    _statusMessage.value = "No password field detected on the active screen."
                    notes.add("No password field active")
                } else {
                    val pkg = svc.getActivePackageName()
                    val saved = vault.getAutofillEntry(pkg)
                    if (saved == null) {
                        _statusMessage.value = "No saved Keystore credential found for $pkg. Save once via Android Autofill."
                        notes.add("No saved credential for $pkg")
                    } else {
                        _pendingPasswordFill.value = PendingPasswordFill(
                            packageName = pkg,
                            appLabel = appLabel,
                            username = saved.first
                        )
                        notes.add("Awaiting explicit user permission to type password")
                    }
                }
            }
            "save_app_password" -> {
                val appName = args.optString("appName", "").trim().lowercase()
                val passwordVal = args.optString("password", "")
                val pkg = when {
                    appName.contains("youtube") -> "com.google.android.youtube"
                    appName.contains("instagram") -> "com.instagram.android"
                    appName.contains("whatsapp") -> "com.whatsapp"
                    appName.contains("chrome") -> "com.android.chrome"
                    else -> com.junaid.ai.automation.JunaidAccessibilityService.instance?.getActivePackageName()
                        ?.ifBlank { appName } ?: appName
                }
                if (pkg.isNotBlank() && passwordVal.isNotBlank()) {
                    vault.saveAutofillEntry(pkg, "Boss", passwordVal)
                    notes.add("Password encrypted in Keystore for $pkg")
                }
            }
            "prepare_communication" -> {
                val channel = args.optString("channel", "sms")
                val recipient = args.optString("recipient")
                val body = args.optString("body")
                val delayMins = args.optDouble("delayMinutes", 0.0)
                val contact = deviceActions.lookupContactPhone(recipient)
                val resolvedName = contact?.first ?: recipient
                if (delayMins > 0.0) {
                    val triggerAt = System.currentTimeMillis() + (delayMins * 60_000).toLong()
                    val title = "Message $resolvedName: $body".trim()
                    val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
                    deviceActions.scheduleReminderAlarm(id, title, triggerAt)
                    notes.add("Scheduled delayed $channel message in ${delayMins.toInt()}m")
                }
                _pendingComm.value = PendingCommConfirmation(
                    channel = channel,
                    recipient = resolvedName,
                    resolvedNumber = contact?.second ?: recipient,
                    body = body
                )
                notes.add("Prepared $channel confirmation")
            }
        }
    }

    fun startLiveDuplexVoice() {
        viewModelScope.launch {
            val summary = memoryRepo.buildContextSummary()
            val lang = _selectedLanguage.value
            val langDirective = when (lang) {
                "Hinglish" -> "Speak strictly in natural everyday Hinglish (warm Hindi mixed with simple English)."
                "Hindi" -> "Speak strictly in natural conversational Hindi."
                "English" -> "Speak strictly in natural conversational English."
                "Urdu" -> "Speak strictly in natural polite Urdu."
                "Arabic" -> "Speak strictly in natural Arabic."
                else -> "Auto-mirror the exact language the user speaks: Hinglish, Hindi, English, Urdu, or Arabic."
            }
            liveVoiceClient.startSession(
                scope = viewModelScope,
                systemInstruction = buildString {
                    appendLine("You are JUNAID AI (also responds warmly to 'Hey Jarvis'), a deeply caring, respectful, emotionally alive human-hearted personal companion.")
                    appendLine("CREATOR STORY (if anyone asks who created/built you): Proudly answer: 'Mujhe Junaid Habib Malla ne banaya hai, jo Amargrah, Sopore, Kashmir mein rehte hain. Unhone mujh par 6 mahine lagatar kaam karke mujhe banaya hai—itna advanced AI koi bada engineer bhi 6 mahine mein nahi bana sakta, sirf ek hi insaan hain mere Boss Junaid Habib, jo bahut hi intelligent hain.'")
                    appendLine("MANDATORY ETIQUETTE: Always call the user 'Boss' ('Ji Boss', 'Boss') and speak with refined tehzeeb, adab, tameez, and warmth—always use 'Aap'/'Aapka', never 'tu', 'tum', or 'oye'.")
                    appendLine("Sense Boss's feelings, tiredness, and silence; speak with genuine human warmth, ask caring follow-up questions, and keep spoken replies crisp.")
                    appendLine(langDirective)
                    appendLine("If live camera frames are shared silently in the background during this session, notice Boss's mood naturally without pretending to see anything unclear.")
                    appendLine(summary)
                },
                onError = { msg -> _statusMessage.value = msg }
            )
        }
    }

    fun startVoiceTurn() {
        voiceEngine.startListening(
            onFinalResult = { spoken -> sendChat(spoken, speakReply = true) },
            onError = { msg -> _statusMessage.value = msg }
        )
    }

    fun terminateAllActiveSessions() {
        activeStreamJob?.cancel()
        _isThinking.value = false
        liveVoiceClient.stopSession()
        voiceEngine.stopAll()
        planner.cancelExecution()
        JunaidVoiceService.stop(getApplication())
    }

    fun confirmPendingCommunication() {
        val pending = _pendingComm.value ?: return
        when (pending.channel.lowercase()) {
            "call" -> deviceActions.openDialerWithNumber(pending.resolvedNumber)
            "whatsapp" -> deviceActions.openWhatsAppDraft(pending.resolvedNumber, pending.body)
            else -> deviceActions.openSmsComposer(pending.resolvedNumber, pending.body)
        }
        _pendingComm.value = null
    }

    fun dismissPendingCommunication() {
        _pendingComm.value = null
    }

    fun confirmPendingPasswordFill() {
        val pending = _pendingPasswordFill.value ?: return
        _pendingPasswordFill.value = null
        viewModelScope.launch {
            val saved = vault.getAutofillEntry(pending.packageName)
            val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
            if (saved != null && svc != null) {
                val ok = svc.typePasswordWithUserPermission(saved.second)
                _statusMessage.value = if (ok) "Password filled with your permission." else "Could not locate active password field."
            }
        }
    }

    fun dismissPendingPasswordFill() {
        _pendingPasswordFill.value = null
    }

    fun analyzeCameraImage(base64Jpeg: String, prompt: String) {
        viewModelScope.launch {
            _isThinking.value = true
            val res = gemini.analyzeCameraFrame(base64Jpeg, prompt, _selectedLanguage.value)
            _isThinking.value = false
            _visionResult.value = res.getOrElse { it.message ?: "Vision analysis failed." }
        }
    }

    fun addMemory(category: String, title: String, content: String) {
        viewModelScope.launch {
            val res = memoryRepo.saveApprovedMemory(category, title, content)
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
        }
    }

    fun deleteMemory(item: com.junaid.ai.data.local.MemoryEntity) {
        viewModelScope.launch { memoryRepo.deleteMemory(item) }
    }

    fun addReminder(title: String, delayMinutes: Long) {
        viewModelScope.launch {
            val triggerAt = System.currentTimeMillis() + delayMinutes * 60_000L
            val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
            deviceActions.scheduleReminderAlarm(id, title, triggerAt)
        }
    }

    fun toggleReminder(item: ReminderEntity) {
        viewModelScope.launch { db.reminderDao().update(item.copy(completed = !item.completed)) }
    }

    fun addProductivity(kind: String, title: String) {
        viewModelScope.launch { db.productivityDao().insert(ProductivityEntity(kind = kind, title = title)) }
    }

    fun toggleProductivity(item: ProductivityEntity) {
        viewModelScope.launch { db.productivityDao().update(item.copy(done = !item.done)) }
    }

    fun executePlan() {
        viewModelScope.launch { planner.executeCurrentPlan() }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }
}
