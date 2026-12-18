package com.junaid.ai.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.junaid.ai.service.JunaidVoiceService
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.components.OrbStatus
import com.junaid.ai.ui.components.StonicOrbCanvas
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Module 03: Minimalist Stonic-Inspired Home Screen.
 * Contains ONLY two primary buttons: 1. VOICE  2. CHAT.
 * Other capabilities live cleanly inside the internal drawer.
 */
@Composable
fun HomeScreen(
    vm: JunaidViewModel,
    onNavigate: (String) -> Unit
) {
    val orbStatus by vm.orbStatus.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val drawerItems = listOf(
        "memory" to "Memory & Learning",
        "productivity" to "AI Activity & Reminders",
        "settings" to "Settings & Privacy"
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = StonicSurface) {
                Text(
                    text = "JUNAID AI Modules",
                    color = StonicTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp)
                )
                drawerItems.forEach { (route, label) ->
                    NavigationDrawerItem(
                        label = { Text(label, color = StonicTextPrimary) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigate(route)
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF0C2418), StonicObsidian),
                        radius = 900f
                    )
                )
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "JUNAID AI",
                        color = StonicTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Open Modules",
                            tint = StonicEmeraldBright
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StonicOrbCanvas(status = orbStatus, orbSize = 216.dp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Personal Android Intelligence",
                        color = StonicTextMuted.copy(alpha = 0.78f),
                        fontSize = 12.sp
                    )
                }

                // ONLY TWO PRIMARY HOME BUTTONS: VOICE & CHAT
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { onNavigate("voice") },
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = CutCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StonicEmerald,
                            contentColor = Color(0xFF031009)
                        )
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("VOICE", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }

                    OutlinedButton(
                        onClick = { onNavigate("chat") },
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = CutCornerShape(10.dp),
                        border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StonicSurface,
                            contentColor = StonicTextPrimary
                        )
                    ) {
                        Icon(
                            Icons.Default.ChatBubbleOutline,
                            contentDescription = null,
                            tint = StonicEmeraldBright,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("CHAT", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceScreen(
    vm: JunaidViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val orbStatus by vm.orbStatus.collectAsState()
    val rms by vm.voiceEngine.rmsDb.collectAsState()
    val partial by vm.voiceEngine.partialTranscript.collectAsState()
    val streaming by vm.streamingReply.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    var backgroundServiceOn by remember { mutableStateOf(false) }
    var visionActive by remember { mutableStateOf(false) }

    val selectedLang by vm.selectedLanguage.collectAsState()
    val pendingPass by vm.pendingPasswordFill.collectAsState()
    val liveConnected by vm.liveVoiceClient.isConnected.collectAsState()
    val liveAiSpeaking by vm.liveVoiceClient.aiSpeaking.collectAsState()
    val liveUserText by vm.liveVoiceClient.liveUserText.collectAsState()
    val liveAiText by vm.liveVoiceClient.liveAiText.collectAsState()

    var lastActivityMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastCheckInMs by remember { mutableLongStateOf(0L) }
    var variationIndex by remember { mutableStateOf(0) }

    LaunchedEffect(liveUserText, liveAiText, liveAiSpeaking, rms) {
        if (liveAiSpeaking || rms > 0.12f || liveUserText.isNotBlank() || liveAiText.isNotBlank()) {
            lastActivityMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(visionActive, liveConnected, selectedLang) {
        if (!visionActive || !liveConnected) return@LaunchedEffect
        val prompts = listOf(
            "Observe Boss silently from the hidden camera. Boss has been quiet—speak with deep human affection and tehzeeb, e.g. 'Boss, aap mujhse naraz hain kya? Itni der se baat kyu nahi kar rahe?' or an original warm variation.",
            "Break the silence gracefully with adab and human warmth based on Boss's expression right now, using completely fresh words (always say Boss and Aap).",
            "Send a respectful, affectionate 1-sentence check-in noticing Boss's mood or tiredness from the camera—ask softly if they completed their task or need rest."
        )
        while (true) {
            delay(2000L)
            val now = System.currentTimeMillis()
            if (!liveAiSpeaking && (now - lastActivityMs >= 12_000L) && (now - lastCheckInMs >= 24_000L)) {
                lastCheckInMs = now
                lastActivityMs = now
                val cue = prompts[variationIndex % prompts.size]
                variationIndex += 1
                vm.liveVoiceClient.sendTextPrompt(
                    "[System Spontaneous Camera Silence Check-In]: $cue Speak in $selectedLang."
                )
            }
        }
    }

    // Viewfinder-Free Vision Presence: binds ImageAnalysis (no PreviewView on screen) only when explicitly toggled ON
    DisposableEffect(visionActive, liveConnected) {
        if (visionActive && liveConnected) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            val analyzerExecutor = Executors.newSingleThreadExecutor()
            var lastSentMs = 0L
            providerFuture.addListener({
                runCatching {
                    val provider = providerFuture.get()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analyzerExecutor) { image ->
                        val now = System.currentTimeMillis()
                        if (now - lastSentMs >= 1000L) {
                            lastSentMs = now
                            runCatching {
                                val yBuffer = image.planes[0].buffer
                                val uBuffer = image.planes[1].buffer
                                val vBuffer = image.planes[2].buffer
                                val ySize = yBuffer.remaining()
                                val uSize = uBuffer.remaining()
                                val vSize = vBuffer.remaining()
                                val nv21 = ByteArray(ySize + uSize + vSize)
                                yBuffer.get(nv21, 0, ySize)
                                vBuffer.get(nv21, ySize, vSize)
                                uBuffer.get(nv21, ySize + vSize, uSize)
                                val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
                                val out = ByteArrayOutputStream()
                                yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 60, out)
                                val rawBytes = out.toByteArray()
                                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                                val scaled = Bitmap.createScaledBitmap(bmp, 480, (480 * bmp.height) / bmp.width.coerceAtLeast(1), true)
                                val jpegOut = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 60, jpegOut)
                                val b64 = Base64.encodeToString(jpegOut.toByteArray(), Base64.NO_WRAP)
                                vm.liveVoiceClient.sendVideoFrame(b64)
                            }
                        }
                        image.close()
                    }
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        analysis
                    )
                }
            }, ContextCompat.getMainExecutor(context))
            onDispose {
                runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
                analyzerExecutor.shutdown()
            }
        } else {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            onDispose { }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                visionActive = false
                vm.terminateAllActiveSessions()
                onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home", tint = StonicTextPrimary)
            }
            Text("2-Way AI Voice", color = StonicTextPrimary, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (liveConnected) {
                    IconButton(onClick = { visionActive = !visionActive }) {
                        Icon(
                            imageVector = if (visionActive) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (visionActive) "Stop Camera" else "Start Viewfinder-Free Vision",
                            tint = if (visionActive) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
                Text("Bg", color = StonicTextMuted, fontSize = 11.sp)
                Switch(
                    checked = backgroundServiceOn,
                    onCheckedChange = { enabled ->
                        backgroundServiceOn = enabled
                        if (enabled) JunaidVoiceService.start(context) else JunaidVoiceService.stop(context)
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val effectiveOrb = when {
                liveAiSpeaking -> OrbStatus.SPEAKING
                liveConnected -> OrbStatus.LISTENING
                else -> orbStatus
            }
            StonicOrbCanvas(
                status = effectiveOrb,
                audioLevel = rms,
                orbSize = 190.dp,
                showTerminate = liveConnected || orbStatus != OrbStatus.IDLE,
                onTerminate = {
                    visionActive = false
                    vm.terminateAllActiveSessions()
                }
            )
            if (visionActive && liveConnected) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Camera Active (Silence Check-Ins On)",
                        color = StonicEmeraldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Button(
                        onClick = { visionActive = false },
                        colors = ButtonDefaults.buttonColors(containerColor = StonicCrimson, contentColor = Color.White),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Stop Camera", fontSize = 10.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            val shownUser = if (liveConnected) liveUserText else partial
            val shownAi = if (liveConnected) liveAiText else streaming
            if (shownUser.isNotBlank()) {
                Text(
                    text = "You: $shownUser",
                    color = StonicTextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                )
            }
            if (shownAi.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "JUNAID AI: $shownAi",
                    color = StonicEmeraldBright,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                )
            }
            if (!statusMsg.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(statusMsg.orEmpty(), color = Color(0xFFFCA5A5), fontSize = 12.sp)
            }
            pendingPass?.let { pf ->
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Allow JUNAID AI to type your saved Keystore password for ${pf.username} into ${pf.appLabel}?",
                        color = StonicEmeraldBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.confirmPendingPasswordFill() },
                            colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                        ) { Text("Allow Once", fontSize = 11.sp) }
                        OutlinedButton(onClick = { vm.dismissPendingPasswordFill() }) {
                            Text("Deny", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Auto", "Hinglish", "Hindi", "English").forEach { lang ->
                    OutlinedButton(
                        onClick = { vm.setLanguage(lang) },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(
                            1.dp,
                            if (selectedLang == lang) StonicEmeraldBright else StonicEmerald.copy(alpha = 0.25f)
                        )
                    ) {
                        Text(
                            text = lang,
                            fontSize = 11.sp,
                            color = if (selectedLang == lang) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
            }
            Button(
                onClick = {
                    if (liveConnected) {
                        visionActive = false
                        vm.liveVoiceClient.stopSession()
                    } else {
                        vm.startLiveDuplexVoice()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
            ) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (liveConnected) "End Live 2-Way Voice" else "Start Live 2-Way AI Voice", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { vm.startVoiceTurn() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Turn-Based Speech Loop", color = StonicEmeraldBright)
            }
        }
    }
}
