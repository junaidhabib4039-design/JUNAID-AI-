package com.junaid.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junaid.ai.security.SecureVault
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary

@Composable
private fun ScreenTopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home", tint = StonicTextPrimary)
        }
        Text(title, color = StonicTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun ChatScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val messages by vm.chatMessages.collectAsState()
    val streaming by vm.streamingReply.collectAsState()
    val pendingComm by vm.pendingComm.collectAsState()
    val pendingPass by vm.pendingPasswordFill.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .padding(14.dp)
    ) {
        ScreenTopBar("JUNAID AI Chat", onBack)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { msg ->
                val isUser = msg.role == "user"
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                if (isUser) StonicEmerald.copy(alpha = 0.22f) else StonicSurface,
                                RoundedCornerShape(14.dp)
                            )
                            .border(
                                1.dp,
                                if (isUser) StonicEmerald.copy(alpha = 0.45f) else StonicEmerald.copy(alpha = 0.2f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(12.dp)
                    ) {
                        Column {
                            if (msg.toolSummary.isNotBlank()) {
                                Text(msg.toolSummary, color = StonicEmeraldBright, fontSize = 11.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            Text(msg.text, color = StonicTextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            }
            if (streaming.isNotBlank()) {
                item {
                    Box(
                        modifier = Modifier
                            .background(StonicSurface, RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Text(streaming, color = StonicTextPrimary, fontSize = 14.sp)
                    }
                }
            }
        }

        pendingComm?.let { comm ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text("Confirm ${comm.channel.uppercase()} to ${comm.recipient}", color = StonicEmeraldBright, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (comm.body.isNotBlank()) Text(comm.body, color = StonicTextPrimary, fontSize = 13.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.confirmPendingCommunication() },
                        colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                    ) { Text("Approve") }
                    OutlinedButton(onClick = { vm.dismissPendingCommunication() }) { Text("Cancel") }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        pendingPass?.let { pf ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text(
                    "Allow JUNAID AI to type your saved Keystore password for ${pf.username} into ${pf.appLabel}?",
                    color = StonicEmeraldBright,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.confirmPendingPasswordFill() },
                        colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                    ) { Text("Allow Once") }
                    OutlinedButton(onClick = { vm.dismissPendingPasswordFill() }) { Text("Deny") }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (!statusMsg.isNullOrBlank()) {
            Text(statusMsg.orEmpty(), color = Color(0xFFFCA5A5), fontSize = 12.sp)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Message JUNAID AI...") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            IconButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotEmpty() && !SecureVault.containsSensitiveCredential(trimmed)) {
                        input = ""
                        vm.sendChat(trimmed)
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = StonicEmeraldBright)
            }
        }
    }
}

@Composable
fun MemoryAndPreferencesScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val memories by vm.memories.collectAsState()
    val prefs by vm.preferences.collectAsState()
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .padding(14.dp)
    ) {
        ScreenTopBar("Memory & Adaptive Learning", onBack)

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = { Text("Memory title") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            placeholder = { Text("Approved detail (no passwords/OTPs)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (title.isNotBlank() && content.isNotBlank()) {
                    vm.addMemory("user", title, content)
                    title = ""
                    content = ""
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
        ) { Text("Save Approved Memory") }

        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(memories) { mem ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mem.title, color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(mem.content, color = StonicTextMuted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { vm.deleteMemory(mem) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFCA5A5))
                    }
                }
            }
            items(prefs) { pref ->
                Text(
                    text = "Preference: ${pref.key} = ${pref.value}",
                    color = StonicEmeraldBright,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun ProductivityAndRemindersScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val reminders by vm.reminders.collectAsState()
    val tasks by vm.productivity.collectAsState()
    val plan by vm.activePlan.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .padding(14.dp)
    ) {
        ScreenTopBar("AI Activity & Reminders", onBack)

        Text(
            text = "Ask JUNAID AI by Voice or Chat to add reminders, tasks, or device plans automatically.",
            color = StonicTextMuted,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plan?.let { active ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StonicSurface, RoundedCornerShape(12.dp))
                            .border(1.dp, StonicEmerald.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text("Autonomous Plan: ${active.goal}", color = StonicEmeraldBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        active.steps.forEach { step ->
                            Text("• [${step.status}] ${step.description}", color = StonicTextPrimary, fontSize = 12.sp)
                        }
                        if (active.isRunning) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(onClick = { vm.planner.cancelExecution() }) {
                                Text("Stop / Cancel", color = Color(0xFFFCA5A5))
                            }
                        }
                    }
                }
            }
            items(reminders) { r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = r.completed, onCheckedChange = { vm.toggleReminder(r) })
                    Text("Reminder: ${r.title}", color = StonicTextPrimary, fontSize = 13.sp)
                }
            }
            items(tasks) { t ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = t.done, onCheckedChange = { vm.toggleProductivity(t) })
                    Text("[${t.kind}] ${t.title}", color = StonicTextPrimary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val speed by vm.speechSpeed.collectAsState()
    val selectedLang by vm.selectedLanguage.collectAsState()
    val hasExistingKey = remember { vm.vault.getGeminiApiKey().isNotEmpty() }
    var connMode by remember { mutableStateOf(vm.vault.getConnectionMode()) }
    var backendUrlInput by remember { mutableStateOf(vm.vault.getBackendUrl()) }
    var newKeyInput by remember { mutableStateOf("") }
    var modelInput by remember { mutableStateOf(vm.vault.getSelectedModel()) }
    var respSpeed by remember { mutableStateOf(vm.vault.getResponseSpeed()) }
    var savedBanner by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ScreenTopBar("Backend, API Key & Settings", onBack) }

        item {
            Text("Connection Mode", color = StonicEmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { connMode = "direct" },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connMode == "direct") StonicEmerald else StonicSurface,
                        contentColor = if (connMode == "direct") Color(0xFF031009) else StonicTextPrimary
                    )
                ) { Text("Direct API Key", fontSize = 12.sp) }
                Button(
                    onClick = { connMode = "backend" },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connMode == "backend") StonicEmerald else StonicSurface,
                        contentColor = if (connMode == "backend") Color(0xFF031009) else StonicTextPrimary
                    )
                ) { Text("Backend Proxy", fontSize = 12.sp) }
            }
        }

        if (connMode == "backend") {
            item {
                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = { backendUrlInput = it },
                    label = { Text("Backend Server URL (APP_URL)") },
                    placeholder = { Text("https://your-server.run.app") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            item {
                Text(
                    text = if (hasExistingKey) "Gemini API Key: Stored securely in Android Keystore (preserved)." else "Gemini API Key: Not set.",
                    color = StonicEmeraldBright,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = newKeyInput,
                    onValueChange = { newKeyInput = it },
                    placeholder = { Text(if (hasExistingKey) "Leave blank to keep existing key" else "Enter your Gemini API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "gemini-2.5-flash-lite" to "Ultra Fast",
                        "gemini-2.5-flash" to "Fast",
                        "gemini-2.5-pro" to "Deep"
                    ).forEach { (id, label) ->
                        OutlinedButton(
                            onClick = { modelInput = id },
                            modifier = Modifier.weight(1f)
                        ) { Text(label, fontSize = 11.sp) }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    label = { Text("Gemini Model ID") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            Text("Answer Speed", color = StonicTextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("fast" to "Fast", "balanced" to "Balanced", "deep" to "Deep").forEach { (key, label) ->
                    Button(
                        onClick = { respSpeed = key },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (respSpeed == key) StonicEmerald else StonicSurface,
                            contentColor = if (respSpeed == key) Color(0xFF031009) else StonicTextPrimary
                        )
                    ) { Text(label, fontSize = 12.sp) }
                }
            }
        }

        item {
            Text("Voice & Chat Language: $selectedLang", color = StonicTextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Auto", "Hinglish", "Hindi", "English").forEach { lang ->
                    OutlinedButton(
                        onClick = { vm.setLanguage(lang) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            lang,
                            fontSize = 11.sp,
                            color = if (selectedLang == lang) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    vm.vault.setConnectionMode(connMode)
                    vm.vault.setBackendUrl(backendUrlInput)
                    vm.vault.setResponseSpeed(respSpeed)
                    val updatedKey = vm.vault.saveGeminiApiKeyIfProvided(newKeyInput)
                    vm.vault.setSelectedModel(modelInput)
                    newKeyInput = ""
                    savedBanner = if (connMode == "backend") {
                        "Backend proxy & speed saved."
                    } else if (updatedKey) {
                        "New API key, model & speed saved in Keystore."
                    } else {
                        "Settings updated. Existing API key preserved."
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
            ) { Text("Save Configuration") }

            if (savedBanner.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(savedBanner, color = StonicEmeraldBright, fontSize = 12.sp)
            }
        }

        item {
            Text("Voice Speed: ${"%.2f".format(speed)}x", color = StonicTextPrimary, fontSize = 13.sp)
            Slider(value = speed, onValueChange = { vm.setVoiceSpeed(it) }, valueRange = 0.7f..1.4f)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { vm.appControl.openAccessibilitySettings() },
                    modifier = Modifier.weight(1f)
                ) { Text("Accessibility", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { vm.appControl.openAutofillSettings() },
                    modifier = Modifier.weight(1f)
                ) { Text("Autofill", fontSize = 12.sp) }
            }
        }
    }
}
