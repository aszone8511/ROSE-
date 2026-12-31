package com.rose.os.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SpeakerMatcher
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SetupTab(val label: String) {
    AI("AI Brain"),
    PHONE("Phone"),
    VOICE("Voice"),
    MEMORY("Memory")
}

@Composable
fun SetupAndVisionScreen(
    app: RoseApplication,
    activeUser: UserProfile,
    onActiveUserChanged: (UserProfile) -> Unit,
    onOpenLockOverlay: () -> Unit,
    onStartVoiceService: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val accConnected by RoseAccessibilityService.isConnected.collectAsState()
    val notifConnected by RoseNotificationListenerService.isConnected.collectAsState()

    var activeTab by remember { mutableStateOf(SetupTab.AI) }
    var tick by remember { mutableIntStateOf(0) }
    var statusNote by remember { mutableStateOf("100% free setup — keys are encrypted inside Android Keystore.") }
    var showCameraPreview by remember { mutableStateOf(false) }
    var newGuestName by remember { mutableStateOf("") }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var testResultMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasMicPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPerm = results[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasMicPerm = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPerm
        statusNote = "Permissions updated."
    }

    val users = remember(tick) { app.db.listUsers() }
    val learnedApps = remember(tick) { app.db.listLearnedApps() }
    val memories = remember(tick) { app.db.listMemories(20) }
    val lessons = remember(tick) { app.selfImprovement.lessons() }
    val secEvents = remember(tick) { app.db.listSecurityEvents(10) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 78.dp)
    ) {
        Text("CONTROL STUDIO", color = RoseColors.RosePrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text(statusNote, color = RoseColors.TextMuted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))

        // Clean 4-tab switcher replacing cluttered v1 wall
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SetupTab.entries.forEach { tab ->
                val sel = tab == activeTab
                Text(
                    tab.label,
                    color = if (sel) Color.White else RoseColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) RoseColors.RosePrimary.copy(alpha = 0.28f) else RoseColors.Glass)
                        .border(1.dp, if (sel) RoseColors.RosePrimary else RoseColors.GlassBorder, RoundedCornerShape(14.dp))
                        .clickable { activeTab = tab }
                        .padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (activeTab) {
                SetupTab.AI -> {
                    item {
                        FreeProviderPresets.defaults().forEach { preset ->
                            var keyText by remember(preset.id, tick) { mutableStateOf(app.vault.getSecret("api_key_${preset.id}")) }
                            var modelText by remember(preset.id, tick) { mutableStateOf(app.vault.getString("model_${preset.id}", preset.model)) }
                            val isLocal = preset.baseUrl.startsWith("http://127.0.0.1")
                            val testMsg = testResultMap[preset.id]
                            GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(preset.displayName, color = RoseColors.JarvisGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    RoseHudInput(modelText, { modelText = it }, "Model name", RoseColors.JarvisGold)
                                    if (!isLocal) {
                                        RoseHudInput(keyText, { keyText = it }, "Paste free API key", RoseColors.JarvisGold, isPassword = true)
                                    } else {
                                        Text("Runs offline at ${preset.baseUrl} (no key needed)", color = RoseColors.TextMuted, fontSize = 10.sp)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        StudioBtn("Save", RoseColors.JarvisGold) {
                                            app.vault.putSecret("api_key_${preset.id}", keyText.trim())
                                            app.vault.putString("model_${preset.id}", modelText.trim())
                                            app.refreshProviderCache()
                                            statusNote = "Saved ${preset.displayName} securely."
                                            tick++
                                        }
                                        StudioBtn("Test Connection", RoseColors.FridayCyan) {
                                            val candidate = preset.copy(apiKey = keyText.trim(), model = modelText.trim())
                                            testResultMap = testResultMap + (preset.id to "Testing...")
                                            scope.launch {
                                                val res = AiRouter(listOf(candidate), app.transport).testProvider(candidate)
                                                testResultMap = testResultMap + (preset.id to res.text)
                                            }
                                        }
                                    }
                                    if (!testMsg.isNullOrBlank()) {
                                        Text(
                                            testMsg,
                                            color = if (testMsg.startsWith("Connected")) RoseColors.Success else RoseColors.Warning,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SetupTab.PHONE -> {
                    item {
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("SYSTEM BRIDGES", color = RoseColors.FridayCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                StatusLine("Accessibility (See & Tap)", accConnected)
                                StatusLine("Notification Awareness", notifConnected)
                                StatusLine("Microphone Permission", hasMicPerm)
                                StatusLine("Camera Permission", hasCameraPerm)
                                StatusLine("Termux Installed", app.termuxBridge.isTermuxInstalled())
                                StatusLine("Termux:API Installed", app.termuxBridge.isTermuxApiInstalled())
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Grant Mic/Cam", RoseColors.RosePrimary) {
                                        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS))
                                    }
                                    StudioBtn("Accessibility", RoseColors.FridayCyan) { app.systemBridge.openAccessibilitySettings() }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Set Home App", RoseColors.JarvisGold) { app.systemBridge.openDefaultHomeSettings() }
                                    StudioBtn("Notifications", RoseColors.FridayCyan) { app.systemBridge.openNotificationListenerSettings() }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Wake Service", RoseColors.Success) { onStartVoiceService() }
                                    StudioBtn("Lock Overlay", RoseColors.UltronCrimson) { onOpenLockOverlay() }
                                }
                            }
                        }
                    }

                    item {
                        GlassCard(accent = RoseColors.RosePrimary, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("CAMERA VISION PREVIEW", color = RoseColors.RosePrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    StudioBtn(if (showCameraPreview) "Hide" else "Open", RoseColors.RosePrimary, enabled = hasCameraPerm) {
                                        showCameraPreview = !showCameraPreview
                                    }
                                }
                                if (!hasCameraPerm) {
                                    Text("Tap 'Grant Mic/Cam' above to enable live preview.", color = RoseColors.TextMuted, fontSize = 11.sp)
                                } else if (showCameraPreview) {
                                    AndroidView(
                                        modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(12.dp)),
                                        factory = { ctx ->
                                            val pv = PreviewView(ctx)
                                            val future = ProcessCameraProvider.getInstance(ctx)
                                            future.addListener({
                                                val provider = future.get()
                                                val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                                                runCatching {
                                                    provider.unbindAll()
                                                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                                                }
                                            }, ContextCompat.getMainExecutor(ctx))
                                            pv
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                SetupTab.VOICE -> {
                    item {
                        GlassCard(accent = RoseColors.Success, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("MULTI-USER VOICE RECOGNITION", color = RoseColors.Success, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                Text("Tap Enroll while speaking normally for 2 seconds. Sensitive actions still require Android Biometric/PIN.", color = RoseColors.TextMuted, fontSize = 10.sp)
                                users.forEach { user ->
                                    GlassCard(accent = if (user.id == activeUser.id) RoseColors.Success else RoseColors.GlassBorder, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${user.displayName} (${user.role.label})", color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                Text(if (user.voiceSignature.isNotEmpty()) "VOICE SAVED" else "NO VOICE", color = if (user.voiceSignature.isNotEmpty()) RoseColors.Success else RoseColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                StudioBtn(if (user.id == activeUser.id) "Active" else "Switch", RoseColors.Success) { onActiveUserChanged(user) }
                                                StudioBtn(if (isRecordingVoice) "Recording..." else "Enroll Voice", RoseColors.FridayCyan, enabled = !isRecordingVoice) {
                                                    if (!hasMicPerm) {
                                                        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                                    } else {
                                                        isRecordingVoice = true
                                                        statusNote = "Speak clearly for 2 seconds to enroll ${user.displayName}..."
                                                        scope.launch {
                                                            val res = withContext(Dispatchers.IO) { app.voiceEngine.captureVoiceSignature(2200) }
                                                            res.onSuccess { vec ->
                                                                val updated = user.copy(voiceSignature = vec)
                                                                app.db.upsertUser(updated)
                                                                if (activeUser.id == updated.id) onActiveUserChanged(updated)
                                                                statusNote = "Enrolled voice signature for ${user.displayName}!"
                                                                tick++
                                                            }.onFailure { e ->
                                                                statusNote = e.message ?: "Voice enrollment failed."
                                                            }
                                                            isRecordingVoice = false
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Test Speaker Match", RoseColors.JarvisGold, enabled = !isRecordingVoice) {
                                        if (!hasMicPerm) {
                                            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                        } else {
                                            isRecordingVoice = true
                                            statusNote = "Speak for 2 seconds to identify speaker..."
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) { app.voiceEngine.captureVoiceSignature(2200) }
                                                res.onSuccess { vec ->
                                                    val match = SpeakerMatcher.identify(vec.toFloatArray(), users, threshold = 0.85f)
                                                    if (match != null) {
                                                        onActiveUserChanged(match.profile)
                                                        statusNote = "Matched ${match.profile.displayName} (${(match.confidence * 100).toInt()}% confidence)!"
                                                    } else {
                                                        statusNote = "No enrolled speaker matched above 85% threshold."
                                                    }
                                                }.onFailure { e ->
                                                    statusNote = e.message ?: "Test failed."
                                                }
                                                isRecordingVoice = false
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RoseHudInput(newGuestName, { newGuestName = it }, "Add authorized guest name", RoseColors.Success, modifier = Modifier.weight(1f))
                                    StudioBtn("Add", RoseColors.Success, enabled = newGuestName.isNotBlank()) {
                                        val guest = UserProfile(
                                            id = "guest-${newGuestName.trim().lowercase().replace(" ", "-")}",
                                            displayName = newGuestName.trim(),
                                            role = AccessLevel.TRUSTED_GUEST,
                                            grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS, RoseCapability.WEB_RESEARCH),
                                            communicationStyle = "Friendly and helpful within guest permissions"
                                        )
                                        app.db.upsertUser(guest)
                                        newGuestName = ""
                                        statusNote = "Added guest ${guest.displayName}."
                                        tick++
                                    }
                                }
                            }
                        }
                    }
                }

                SetupTab.MEMORY -> {
                    item {
                        GlassCard(accent = RoseColors.UltronSlate, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("TERMUX SELF-EDIT & OFFLINE AI", color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(app.termuxBridge.selfEditScript(), color = RoseColors.FridayCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StudioBtn("Copy Self-Edit", RoseColors.FridayCyan) {
                                        app.systemBridge.writeClipboard("ROSE Self-Edit", app.termuxBridge.selfEditScript())
                                        statusNote = "Copied safe git-branch script."
                                    }
                                    StudioBtn("Copy Ollama", RoseColors.JarvisGold) {
                                        app.systemBridge.writeClipboard("ROSE Ollama", app.termuxBridge.ollamaSetupScript())
                                        statusNote = "Copied Termux Ollama script."
                                    }
                                }
                            }
                        }
                    }

                    item {
                        GlassCard(accent = RoseColors.UltronCrimson, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("MEMORIES (${memories.size}) • APPS (${learnedApps.size})", color = RoseColors.UltronCrimson, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                memories.take(6).forEach { m -> Text("• ${m.content}", color = RoseColors.TextPrimary, fontSize = 11.sp) }
                                if (memories.isEmpty()) Text("Say 'Remember ...' in Talk tab to save notes.", color = RoseColors.TextMuted, fontSize = 10.sp)
                                Spacer(Modifier.height(6.dp))
                                Text("Learned App Structures:", color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                learnedApps.take(5).forEach { a -> Text("• ${a.appLabel} (${a.visitCount}x): ${a.knownElements.take(4).joinToString()}", color = RoseColors.TextMuted, fontSize = 10.sp) }
                                Spacer(Modifier.height(6.dp))
                                Text("Self-Improvement Lessons (${lessons.size}):", color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                lessons.take(4).forEach { l -> Text("• ${l.problem} → ${l.improvement}", color = RoseColors.TextMuted, fontSize = 10.sp) }
                                Spacer(Modifier.height(6.dp))
                                Text("Security Log (${secEvents.size}):", color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                secEvents.take(4).forEach { s -> Text("• [${s.eventType}] ${s.detail}", color = RoseColors.TextMuted, fontSize = 10.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = RoseColors.TextPrimary, fontSize = 12.sp)
        Text(if (ok) "● ON" else "○ OFF", color = if (ok) RoseColors.Success else RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StudioBtn(label: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = if (enabled) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) color.copy(alpha = 0.24f) else RoseColors.Glass)
            .border(1.dp, if (enabled) color.copy(alpha = 0.65f) else RoseColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    )
}
