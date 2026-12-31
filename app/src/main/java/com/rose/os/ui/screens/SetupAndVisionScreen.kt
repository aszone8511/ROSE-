package com.rose.os.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SpeakerMatcher
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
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
    val preferredId by app.preferredProviderId.collectAsState()
    val cachedProviders by app.cachedProviders.collectAsState()

    var activeTab by remember { mutableStateOf(SetupTab.AI) }
    var tick by remember { mutableIntStateOf(0) }
    var statusNote by remember { mutableStateOf("Cloud AI only — paste any free key to auto-detect, fetch live models, and verify.") }
    var smartKey by remember { mutableStateOf("") }
    var smartBusy by remember { mutableStateOf(false) }
    var showCameraPreview by remember { mutableStateOf(false) }
    var newGuestName by remember { mutableStateOf("") }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var testResultMap by remember { mutableStateOf<Map<String, Pair<Boolean, String>>>(emptyMap()) }
    var modelsMap by remember {
        mutableStateOf(
            FreeProviderPresets.defaults().associate { p ->
                p.id to app.loadDiscoveredModels(p.id).ifEmpty { p.fallbackModels }
            }
        )
    }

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
            .padding(bottom = 80.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CONTROL STUDIO", color = RoseColors.RosePrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            LuminousBadge(
                text = if (app.readyProviderCount() > 0) "${app.readyProviderCount()} AI SAVED" else "NO AI KEY",
                color = if (app.readyProviderCount() > 0) RoseColors.Success else RoseColors.Warning,
                pulsing = app.readyProviderCount() == 0
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(statusNote, color = RoseColors.TextSecondary, fontSize = 11.sp)
        app.vault.lastVaultWarning?.let { warn ->
            Text("⚠ $warn", color = RoseColors.Warning, fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))

        // Clean 4-tab bar
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SetupTab.entries.forEach { tab ->
                val sel = tab == activeTab
                Text(
                    tab.label,
                    color = if (sel) Color.White else RoseColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) RoseColors.RosePrimary.copy(alpha = 0.28f) else RoseColors.Glass)
                        .border(0.9.dp, if (sel) RoseColors.RosePrimary else RoseColors.GlassBorder, RoundedCornerShape(14.dp))
                        .clickable { activeTab = tab }
                        .padding(vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (activeTab) {
                SetupTab.AI -> {
                    // 1-Tap SMART CONNECT Hero Card
                    item {
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("⚡ SMART CONNECT", color = RoseColors.FridayCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                                    Text("AUTO-DETECT", color = RoseColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                }
                                Text(
                                    "Paste any free API key (OpenRouter sk-or-..., Gemini AIza..., Groq gsk_..., NVIDIA nvapi-...). ROSE detects the provider, pulls live working models, tests latency, and saves it automatically.",
                                    color = RoseColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RoseHudInput(
                                        value = smartKey,
                                        onValueChange = { smartKey = it },
                                        placeholder = "Paste API key here...",
                                        accent = RoseColors.FridayCyan,
                                        isPassword = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StudioBtn(
                                        label = if (smartBusy) "Testing..." else "Connect",
                                        color = RoseColors.FridayCyan,
                                        enabled = !smartBusy && smartKey.isNotBlank()
                                    ) {
                                        smartBusy = true
                                        val raw = smartKey
                                        statusNote = "Detecting provider & fetching live models..."
                                        scope.launch {
                                            val result = AiRouter(emptyList(), app.transport).autoConnect(raw)
                                            if (result.availableModels.isNotEmpty()) {
                                                modelsMap = modelsMap + (result.provider.id to result.availableModels)
                                                app.saveDiscoveredModels(result.provider.id, result.availableModels)
                                            }
                                            if (result.success) {
                                                app.saveProviderConfig(
                                                    result.provider.id,
                                                    result.provider.apiKey,
                                                    result.provider.model,
                                                    result.provider.baseUrl
                                                )
                                                app.setPreferredProvider(result.provider.id)
                                                smartKey = ""
                                                testResultMap = testResultMap + (result.provider.id to (true to result.message))
                                                statusNote = result.message
                                                tick++
                                            } else {
                                                testResultMap = testResultMap + (result.provider.id to (false to result.message))
                                                statusNote = result.message
                                            }
                                            smartBusy = false
                                        }
                                    }
                                }
                                if (smartKey.isNotBlank()) {
                                    val guessed = AiSanitizer.detectProviderId(smartKey)
                                    Text(
                                        "Detected key type: ${FreeProviderPresets.defaults().firstOrNull { it.id == guessed }?.displayName ?: guessed}",
                                        color = RoseColors.Success,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }

                    // Individual verified cloud provider cards with LIVE model picker
                    items(cachedProviders.size) { idx ->
                        val preset = cachedProviders[idx]
                        val isDefault = preset.id == preferredId || (preferredId.isBlank() && preset.apiKey.isNotBlank() && idx == cachedProviders.indexOfFirst { it.apiKey.isNotBlank() })
                        var keyText by remember(preset.id, tick) { mutableStateOf(preset.apiKey) }
                        var modelText by remember(preset.id, tick) { mutableStateOf(preset.model) }
                        var urlText by remember(preset.id, tick) { mutableStateOf(preset.baseUrl) }
                        var busy by remember(preset.id) { mutableStateOf(false) }
                        val liveModels = modelsMap[preset.id].orEmpty()
                        val testOutcome = testResultMap[preset.id]
                        val cardAccent = if (isDefault) RoseColors.Success else if (preset.apiKey.isNotBlank()) RoseColors.JarvisGold else RoseColors.GlassBorder

                        GlassCard(accent = cardAccent, showBrackets = isDefault, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(preset.displayName, color = if (isDefault) RoseColors.Success else RoseColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (isDefault) {
                                            LuminousBadge("DEFAULT", RoseColors.Success)
                                        }
                                        if (preset.getKeyUrl.isNotBlank()) {
                                            Text(
                                                "Get Key ↗",
                                                color = RoseColors.FridayCyan,
                                                fontSize = 10.sp,
                                                modifier = Modifier.clickable {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preset.getKeyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                RoseHudInput(keyText, { keyText = it }, "Paste API key", cardAccent, isPassword = true)
                                RoseHudInput(modelText, { modelText = it }, "Model ID (or tap Fetch Models)", cardAccent)
                                if (preset.id == "custom-openai") {
                                    RoseHudInput(urlText, { urlText = it }, "Base URL (e.g. https://router.huggingface.co/v1)", cardAccent)
                                }

                                // Clickable LIVE model picker chips!
                                if (liveModels.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        items(liveModels.take(16)) { mId ->
                                            val active = mId == modelText.trim()
                                            Text(
                                                mId.substringAfterLast("/"),
                                                color = if (active) Color.White else RoseColors.TextMuted,
                                                fontSize = 9.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (active) RoseColors.FridayCyan.copy(alpha = 0.28f) else RoseColors.Void)
                                                    .border(0.8.dp, if (active) RoseColors.FridayCyan else RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                                                    .clickable { modelText = mId }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Fetch Models", RoseColors.JarvisGold, enabled = !busy) {
                                        busy = true
                                        val cand = preset.copy(apiKey = AiSanitizer.cleanApiKey(keyText), baseUrl = AiSanitizer.cleanBaseUrl(urlText))
                                        statusNote = "Fetching live models from ${preset.displayName}..."
                                        scope.launch {
                                            val res = AiRouter(emptyList(), app.transport).fetchAvailableModels(cand)
                                            res.onSuccess { list ->
                                                modelsMap = modelsMap + (preset.id to list)
                                                app.saveDiscoveredModels(preset.id, list)
                                                if (list.isNotEmpty() && modelText !in list) modelText = list.first()
                                                statusNote = "Found ${list.size} active model(s) on ${preset.displayName}!"
                                                testResultMap = testResultMap + (preset.id to (true to "Loaded ${list.size} live models — tap a chip to select."))
                                            }.onFailure { err ->
                                                testResultMap = testResultMap + (preset.id to (false to (err.message ?: "Failed to fetch models")))
                                                statusNote = err.message ?: "Failed to fetch models."
                                            }
                                            busy = false
                                        }
                                    }
                                    StudioBtn("Test", RoseColors.FridayCyan, enabled = !busy) {
                                        busy = true
                                        val cand = preset.copy(
                                            apiKey = AiSanitizer.cleanApiKey(keyText),
                                            model = AiSanitizer.cleanModelId(modelText),
                                            baseUrl = AiSanitizer.cleanBaseUrl(urlText)
                                        )
                                        testResultMap = testResultMap + (preset.id to (true to "Pinging ${cand.model}..."))
                                        scope.launch {
                                            val res = AiRouter(listOf(cand), app.transport).testProvider(cand)
                                            testResultMap = testResultMap + (preset.id to (res.success to res.text))
                                            statusNote = res.text
                                            if (res.success) {
                                                app.saveProviderConfig(cand.id, cand.apiKey, cand.model, cand.baseUrl)
                                                tick++
                                            }
                                            busy = false
                                        }
                                    }
                                    StudioBtn("Save", RoseColors.RosePrimary) {
                                        app.saveProviderConfig(preset.id, keyText, modelText, urlText)
                                        statusNote = "Saved ${preset.displayName} (${AiSanitizer.cleanModelId(modelText)})."
                                        tick++
                                    }
                                    if (!isDefault && keyText.isNotBlank()) {
                                        StudioBtn("Use", RoseColors.Success) {
                                            app.saveProviderConfig(preset.id, keyText, modelText, urlText)
                                            app.setPreferredProvider(preset.id)
                                            statusNote = "Switched default AI to ${preset.displayName}!"
                                            tick++
                                        }
                                    }
                                }

                                if (testOutcome != null) {
                                    Text(
                                        testOutcome.second,
                                        color = if (testOutcome.first) RoseColors.Success else RoseColors.Danger,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                SetupTab.PHONE -> {
                    item {
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("SYSTEM BRIDGES", color = RoseColors.FridayCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                                StatusLine("Accessibility (See & Tap)", accConnected)
                                StatusLine("Notification Awareness", notifConnected)
                                StatusLine("Microphone Permission", hasMicPerm)
                                StatusLine("Camera Permission", hasCameraPerm)
                                StatusLine("Termux Installed", app.termuxBridge.isTermuxInstalled())
                                StatusLine("Termux:API Installed", app.termuxBridge.isTermuxApiInstalled())
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Grant Mic/Cam", RoseColors.RosePrimary) {
                                        val perms = buildList {
                                            add(Manifest.permission.RECORD_AUDIO)
                                            add(Manifest.permission.CAMERA)
                                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                                add(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }.toTypedArray()
                                        permLauncher.launch(perms)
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
                                Text("MULTI-USER VOICE PROFILES", color = RoseColors.Success, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                Text("Tap Enroll while speaking clearly for 2s. Sensitive actions always require Android Biometric/PIN.", color = RoseColors.TextMuted, fontSize = 10.sp)
                                users.forEach { user ->
                                    GlassCard(accent = if (user.id == activeUser.id) RoseColors.Success else RoseColors.GlassBorder, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${user.displayName} (${user.role.label})", color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                LuminousBadge(if (user.voiceSignature.isNotEmpty()) "VOICE READY" else "NO VOICE", if (user.voiceSignature.isNotEmpty()) RoseColors.Success else RoseColors.TextMuted)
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
                                                                statusNote = "Enrolled voice profile for ${user.displayName}!"
                                                                tick++
                                                            }.onFailure { e -> statusNote = e.message ?: "Voice enrollment failed." }
                                                            isRecordingVoice = false
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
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
                                                    statusNote = "Matched ${match.profile.displayName} (${(match.confidence * 100).toInt()}%)!"
                                                } else {
                                                    statusNote = "No enrolled voice matched above 85%."
                                                }
                                            }.onFailure { e -> statusNote = e.message ?: "Test failed." }
                                            isRecordingVoice = false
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
                                            communicationStyle = "Friendly and concise within guest limits"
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
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("TERMUX SAFE SELF-EDIT BRANCH", color = RoseColors.FridayCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(app.termuxBridge.selfEditScript(), color = RoseColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                StudioBtn("Copy Self-Edit Script", RoseColors.FridayCyan) {
                                    app.systemBridge.writeClipboard("ROSE Self-Edit", app.termuxBridge.selfEditScript())
                                    statusNote = "Copied safe git-branch script to clipboard."
                                }
                            }
                        }
                    }
                    item {
                        GlassCard(accent = RoseColors.UltronCrimson, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("MEMORIES (${memories.size}) • LEARNED APPS (${learnedApps.size})", color = RoseColors.UltronCrimson, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                memories.take(6).forEach { m -> Text("• ${m.content}", color = RoseColors.TextPrimary, fontSize = 11.sp) }
                                if (memories.isEmpty()) Text("Say 'Remember ...' in Talk tab to save notes.", color = RoseColors.TextMuted, fontSize = 10.sp)
                                Spacer(Modifier.height(6.dp))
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
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = RoseColors.TextPrimary, fontSize = 12.sp)
        LuminousBadge(if (ok) "ONLINE" else "OFF", if (ok) RoseColors.Success else RoseColors.TextMuted, pulsing = ok)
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
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) color.copy(alpha = 0.24f) else RoseColors.Glass)
            .border(0.9.dp, if (enabled) color.copy(alpha = 0.7f) else RoseColors.GlassBorder, RoundedCornerShape(11.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp)
    )
}
