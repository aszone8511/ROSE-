package com.rose.os.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SpeakerMatcher
import com.rose.os.core.security.UserProfile
import com.rose.os.core.storage.RoseBackupCodec
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.storage.LearnedAppStructure
import com.rose.os.platform.storage.MemoryRecord
import com.rose.os.platform.storage.SecurityEventRecord
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.platform.voice.RoseVoiceService
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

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
    isGuestLocked: Boolean = false,
    onActiveUserChanged: (UserProfile) -> Unit,
    onRequestUnlockOwner: () -> Unit = {},
    onOpenLockOverlay: () -> Unit,
    onToggleWakeService: () -> Unit,
    onPreviewFile: (String) -> Unit,
    onSummarizeNotifications: (String) -> Unit,
    onRunTermuxCommand: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val accConnected by RoseAccessibilityService.isConnected.collectAsState()
    val notifConnected by RoseNotificationListenerService.isConnected.collectAsState()
    val capturedNotes by RoseNotificationListenerService.notifications.collectAsState()
    val wakeRunning by RoseVoiceService.serviceRunning.collectAsState()
    val preferredId by app.preferredProviderId.collectAsState()
    val cachedProviders by app.cachedProviders.collectAsState()
    val workspaceRev by app.workspaceRevision.collectAsState()
    val readyCount = cachedProviders.count { it.apiKey.isNotBlank() }

    var activeTab by remember { mutableStateOf(SetupTab.AI) }
    var tick by remember { mutableIntStateOf(0) }
    var statusNote by remember { mutableStateOf("Cloud AI only — paste any free key to auto-detect, fetch live models, and verify.") }
    var smartKey by remember { mutableStateOf("") }
    var smartBusy by remember { mutableStateOf(false) }
    var showCameraPreview by remember { mutableStateOf(false) }
    var visionPrompt by remember { mutableStateOf("Describe what you see clearly in 2-3 sentences.") }
    var visionResult by remember { mutableStateOf<String?>(null) }
    var visionBusy by remember { mutableStateOf(false) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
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
    var canDrawOverlays by remember { mutableStateOf(app.systemBridge.canDrawOverlays()) }
    var ignoringBattery by remember { mutableStateOf(app.systemBridge.isIgnoringBatteryOptimizations()) }
    var termuxInstalled by remember { mutableStateOf(app.termuxBridge.isTermuxInstalled()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                hasMicPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                canDrawOverlays = app.systemBridge.canDrawOverlays()
                ignoringBattery = app.systemBridge.isIgnoringBatteryOptimizations()
                termuxInstalled = app.termuxBridge.isTermuxInstalled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPerm = results[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasMicPerm = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPerm
        statusNote = "Permissions updated."
    }

    val safExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val msg = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = RoseBackupCodec.encode(app.db.exportBackupBundle(app.marketplace.listAll()))
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("Could not open selected file for writing.")
                        "Saved backup file (${json.length} chars, no API keys included)."
                    }.getOrElse { "File export failed: ${it.message}" }
                }
                statusNote = msg
            }
        }
    }

    val safImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: error("Could not read selected file.")
                        val bundle = RoseBackupCodec.decode(raw).getOrThrow()
                        val summary = app.db.importBackupBundle(bundle)
                        val exts = app.db.listExtensions()
                        if (exts.isNotEmpty()) app.marketplace.replaceAll(exts)
                        app.selfImprovement.replaceAll(app.db.listLessons(limit = 200))
                        app.db.logSecurityEvent("BACKUP_RESTORE", "SAF: ${summary.take(110)}")
                        summary
                    }
                }
                statusNote = outcome.fold(
                    onSuccess = { it },
                    onFailure = { "Restore rejected: ${it.message}" }
                )
                tick++
            }
        }
    }

    var users by remember { mutableStateOf<List<UserProfile>>(emptyList()) }
    var learnedApps by remember { mutableStateOf<List<LearnedAppStructure>>(emptyList()) }
    var memories by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
    var lessons by remember { mutableStateOf<List<LessonEntry>>(emptyList()) }
    var secEvents by remember { mutableStateOf<List<SecurityEventRecord>>(emptyList()) }
    var workspaceFiles by remember { mutableStateOf<List<WorkspaceFileInfo>>(emptyList()) }

    LaunchedEffect(tick, workspaceRev) {
        val loaded = withContext(Dispatchers.IO) {
            listOf(
                app.db.listUsers(),
                app.db.listLearnedApps(),
                app.db.listMemories(25),
                app.selfImprovement.lessons(),
                app.db.listSecurityEvents(12),
                app.workspaceStore.listFiles()
            )
        }
        @Suppress("UNCHECKED_CAST")
        users = loaded[0] as List<UserProfile>
        @Suppress("UNCHECKED_CAST")
        learnedApps = loaded[1] as List<LearnedAppStructure>
        @Suppress("UNCHECKED_CAST")
        memories = loaded[2] as List<MemoryRecord>
        @Suppress("UNCHECKED_CAST")
        lessons = loaded[3] as List<LessonEntry>
        @Suppress("UNCHECKED_CAST")
        secEvents = loaded[4] as List<SecurityEventRecord>
        @Suppress("UNCHECKED_CAST")
        workspaceFiles = loaded[5] as List<WorkspaceFileInfo>
    }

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
                text = if (readyCount > 0) "$readyCount AI SAVED" else "NO AI KEY",
                color = if (readyCount > 0) RoseColors.Success else RoseColors.Warning,
                pulsing = readyCount == 0
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(statusNote, color = RoseColors.TextSecondary, fontSize = 11.sp)
        app.vault.lastVaultWarning?.let { warn ->
            Text("⚠ $warn", color = RoseColors.Warning, fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))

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
                    item {
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("⚡ SMART CONNECT", color = RoseColors.FridayCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                                    Text("AUTO-DETECT", color = RoseColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                }
                                Text(
                                    "Paste any free API key (OpenRouter sk-or-..., Gemini AIza..., Groq gsk_..., NVIDIA nvapi-...). ROSE detects the provider, fetches live working models, tests latency, and saves it automatically.",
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
                                                app.saveProviderConfig(result.provider.id, result.provider.apiKey, result.provider.model, result.provider.baseUrl)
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
                                        if (isDefault) LuminousBadge("DEFAULT", RoseColors.Success)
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
                                    RoseHudInput(urlText, { urlText = it }, "Base URL", cardAccent)
                                }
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
                                    Text(testOutcome.second, color = if (testOutcome.first) RoseColors.Success else RoseColors.Danger, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }

                SetupTab.PHONE -> {
                    item {
                        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("SYSTEM BRIDGES & CROSS-APP WAKE", color = RoseColors.FridayCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                StatusLine("Accessibility (See & Tap)", accConnected)
                                StatusLine("Notification Awareness", notifConnected)
                                StatusLine("Microphone Permission", hasMicPerm)
                                StatusLine("Camera Permission", hasCameraPerm)
                                StatusLine("Always-Listening Wake Service", wakeRunning)
                                StatusLine("Overlay Pill (Cross-App HUD)", canDrawOverlays)
                                StatusLine("Battery Unrestricted", ignoringBattery)
                                StatusLine("Termux Installed", termuxInstalled)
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
                                    StudioBtn(if (wakeRunning) "Stop Wake" else "Start Wake", if (wakeRunning) RoseColors.UltronCrimson else RoseColors.Success) {
                                        onToggleWakeService()
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Overlay HUD", RoseColors.JarvisGold) { app.systemBridge.openOverlaySettings() }
                                    StudioBtn("No Battery Kill", RoseColors.FridayCyan) { app.systemBridge.openBatteryOptimizationSettings() }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Accessibility", RoseColors.FridayCyan) { app.systemBridge.openAccessibilitySettings() }
                                    StudioBtn("Set Home App", RoseColors.JarvisGold) { app.systemBridge.openDefaultHomeSettings() }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StudioBtn("Notifications", RoseColors.FridayCyan) { app.systemBridge.openNotificationListenerSettings() }
                                    StudioBtn("Lock Overlay", RoseColors.UltronCrimson) { onOpenLockOverlay() }
                                }
                                Text(
                                    "Tip: Enable 'Overlay HUD' and 'No Battery Kill' so saying \"Hey Jarvis\", \"Friday\", \"Ultron\", or \"Rose\" wakes ROSE over WhatsApp, Chrome, or Instagram. Note: some phones (Samsung/Xiaomi) play a soft mic beep on Android's built-in SpeechRecognizer.",
                                    color = RoseColors.TextMuted,
                                    fontSize = 9.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }

                    // Notification Digest Card
                    item {
                        GlassCard(accent = RoseColors.JarvisGold, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (isGuestLocked) "NOTIFICATION DIGEST" else "NOTIFICATION DIGEST (${capturedNotes.size})",
                                        color = RoseColors.JarvisGold,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!isGuestLocked && capturedNotes.isNotEmpty()) {
                                            StudioBtn("Summarize AI", RoseColors.FridayCyan) {
                                                val text = capturedNotes.take(10).joinToString("\n") { "- ${it.title}: ${it.text}" }
                                                onSummarizeNotifications("Summarize these phone notifications briefly and highlight anything urgent:\n$text")
                                            }
                                            StudioBtn("Clear", RoseColors.UltronCrimson) { RoseNotificationListenerService.clear() }
                                        }
                                    }
                                }
                                if (isGuestLocked) {
                                    Text("Locked in Guest Mode — verify Owner to view or summarize phone notifications.", color = RoseColors.Warning, fontSize = 10.5.sp)
                                } else if (capturedNotes.isEmpty()) {
                                    Text(if (notifConnected) "No alerts captured yet." else "Enable Notification Awareness above to digest alerts.", color = RoseColors.TextMuted, fontSize = 10.5.sp)
                                } else {
                                    capturedNotes.take(5).forEach { n ->
                                        Text("• ${n.title}: ${n.text}", color = RoseColors.TextPrimary, fontSize = 10.5.sp, maxLines = 2)
                                    }
                                }
                            }
                        }
                    }

                    // Live Camera Vision AI Card (CameraX ImageCapture -> AiRouter.analyzeImage!)
                    item {
                        GlassCard(accent = RoseColors.RosePrimary, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("CAMERA VISION AI", color = RoseColors.RosePrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    StudioBtn(if (showCameraPreview) "Hide" else "Open", RoseColors.RosePrimary, enabled = hasCameraPerm && !isGuestLocked) {
                                        showCameraPreview = !showCameraPreview
                                    }
                                }
                                if (isGuestLocked) {
                                    Text("Locked in Guest Mode — verify Owner to use Camera Vision AI.", color = RoseColors.Warning, fontSize = 11.sp)
                                } else if (!hasCameraPerm) {
                                    Text("Tap 'Grant Mic/Cam' above to enable live camera analysis.", color = RoseColors.TextMuted, fontSize = 11.sp)
                                } else if (showCameraPreview) {
                                    AndroidView(
                                        modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(12.dp)),
                                        factory = { ctx ->
                                            val pv = PreviewView(ctx)
                                            val future = ProcessCameraProvider.getInstance(ctx)
                                            future.addListener({
                                                val provider = future.get()
                                                val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                                                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                                                imageCaptureRef = capture
                                                runCatching {
                                                    provider.unbindAll()
                                                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                                                }
                                            }, ContextCompat.getMainExecutor(ctx))
                                            pv
                                        }
                                    )
                                    RoseHudInput(visionPrompt, { visionPrompt = it }, "Ask about the camera scene...", RoseColors.RosePrimary)
                                    StudioBtn(
                                        if (visionBusy) "Analyzing..." else "Analyze Scene",
                                        RoseColors.FridayCyan,
                                        enabled = !visionBusy && imageCaptureRef != null
                                    ) {
                                        val capture = imageCaptureRef ?: return@StudioBtn
                                        visionBusy = true
                                        visionResult = null
                                        statusNote = "Capturing frame for vision AI..."
                                        capture.takePicture(
                                            ContextCompat.getMainExecutor(context),
                                            object : ImageCapture.OnImageCapturedCallback() {
                                                override fun onCaptureSuccess(image: ImageProxy) {
                                                    scope.launch {
                                                        val b64 = withContext(Dispatchers.IO) {
                                                            var rawBmp: Bitmap? = null
                                                            var rotatedBmp: Bitmap? = null
                                                            var scaledBmp: Bitmap? = null
                                                            try {
                                                                val buf = image.planes[0].buffer
                                                                val bytes = ByteArray(buf.remaining())
                                                                buf.get(bytes)
                                                                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                                                                rawBmp = decoded
                                                                val rotation = image.imageInfo.rotationDegrees
                                                                val upright = if (rotation != 0) {
                                                                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                                                                    Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                                                                        rotatedBmp = it
                                                                    }
                                                                } else {
                                                                    decoded
                                                                }
                                                                val maxSide = 768f
                                                                val scale = (maxSide / maxOf(upright.width, upright.height)).coerceAtMost(1f)
                                                                val finalBmp = if (scale < 1f) {
                                                                    Bitmap.createScaledBitmap(
                                                                        upright,
                                                                        (upright.width * scale).toInt().coerceAtLeast(1),
                                                                        (upright.height * scale).toInt().coerceAtLeast(1),
                                                                        true
                                                                    ).also { scaledBmp = it }
                                                                } else {
                                                                    upright
                                                                }
                                                                val out = ByteArrayOutputStream()
                                                                finalBmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
                                                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                                            } finally {
                                                                if (scaledBmp != null && scaledBmp !== rotatedBmp && scaledBmp !== rawBmp) {
                                                                    scaledBmp?.recycle()
                                                                }
                                                                if (rotatedBmp != null && rotatedBmp !== rawBmp) {
                                                                    rotatedBmp?.recycle()
                                                                }
                                                                rawBmp?.recycle()
                                                                image.close()
                                                            }
                                                        }
                                                        if (b64 == null) {
                                                            visionResult = "Could not decode camera frame."
                                                            statusNote = "Camera decode failed."
                                                        } else {
                                                            val res = app.aiRouter().analyzeImage(visionPrompt.ifBlank { "Describe this image." }, b64, "image/jpeg")
                                                            visionResult = if (res.success) "${res.text}\n(${res.model} · ${res.latencyMs}ms)" else res.text
                                                            statusNote = if (res.success) "Scene analyzed!" else (res.error ?: "Vision failed")
                                                        }
                                                        visionBusy = false
                                                    }
                                                }
                                                override fun onError(exception: ImageCaptureException) {
                                                    visionResult = "Capture failed: ${exception.message}"
                                                    visionBusy = false
                                                }
                                            }
                                        )
                                    }
                                    visionResult?.let {
                                        Text(it, color = RoseColors.TextPrimary, fontSize = 11.sp, lineHeight = 16.sp)
                                    }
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
                                if (isGuestLocked) {
                                    Text(
                                        "Guest Lock is active. Profile switching, enrollment, and guest management require Owner verification.",
                                        color = RoseColors.Warning,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    StudioBtn("Unlock Owner", RoseColors.UltronCrimson) { onRequestUnlockOwner() }
                                } else {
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
                                                                    withContext(Dispatchers.IO) { app.db.upsertUser(updated) }
                                                                    if (activeUser.id == updated.id) onActiveUserChanged(updated)
                                                                    statusNote = "Enrolled voice profile for ${user.displayName}!"
                                                                    tick++
                                                                }.onFailure { e -> statusNote = e.message ?: "Voice enrollment failed." }
                                                                isRecordingVoice = false
                                                            }
                                                        }
                                                    }
                                                    if (user.id != "owner-raza") {
                                                        StudioBtn("Remove", RoseColors.UltronCrimson) {
                                                            scope.launch {
                                                                val deleted = withContext(Dispatchers.IO) { app.db.deleteUser(user.id) }
                                                                if (deleted) {
                                                                    if (activeUser.id == user.id) {
                                                                        users.firstOrNull { it.id == "owner-raza" }?.let(onActiveUserChanged)
                                                                    }
                                                                    statusNote = "Removed guest ${user.displayName}."
                                                                    tick++
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (user.id != "owner-raza") {
                                                    val toggleableCaps = listOf(
                                                        RoseCapability.OPEN_APPS to "Apps",
                                                        RoseCapability.WEB_RESEARCH to "Research",
                                                        RoseCapability.CAMERA_VISION to "Camera",
                                                        RoseCapability.SCREEN_CONTROL to "Screen",
                                                        RoseCapability.SYSTEM_FILES to "Files/Mem"
                                                    )
                                                    LazyRow(
                                                        modifier = Modifier.padding(top = 4.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        items(toggleableCaps) { (cap, shortLabel) ->
                                                            val enabled = cap in user.grantedCapabilities
                                                            Text(
                                                                if (enabled) "✓ $shortLabel" else shortLabel,
                                                                color = if (enabled) Color.White else RoseColors.TextMuted,
                                                                fontSize = 9.sp,
                                                                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Normal,
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(9.dp))
                                                                    .background(if (enabled) RoseColors.Success.copy(alpha = 0.25f) else RoseColors.Void)
                                                                    .border(0.8.dp, if (enabled) RoseColors.Success else RoseColors.GlassBorder, RoundedCornerShape(9.dp))
                                                                    .clickable {
                                                                        val nextCaps = if (enabled) {
                                                                            user.grantedCapabilities - cap
                                                                        } else {
                                                                            user.grantedCapabilities + cap
                                                                        }
                                                                        val updated = user.copy(grantedCapabilities = nextCaps)
                                                                        scope.launch {
                                                                            withContext(Dispatchers.IO) { app.db.upsertUser(updated) }
                                                                            if (activeUser.id == updated.id) onActiveUserChanged(updated)
                                                                            statusNote = "${if (enabled) "Revoked" else "Granted"} $shortLabel for ${user.displayName}."
                                                                            tick++
                                                                        }
                                                                    }
                                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                                            )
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
                                            val cleanName = newGuestName.trim()
                                            val guest = UserProfile(
                                                id = RoseBackupCodec.sanitizeGuestId(cleanName),
                                                displayName = cleanName,
                                                role = AccessLevel.TRUSTED_GUEST,
                                                grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS, RoseCapability.WEB_RESEARCH),
                                                communicationStyle = "Friendly and concise within guest limits"
                                            )
                                            scope.launch {
                                                withContext(Dispatchers.IO) { app.db.upsertUser(guest) }
                                                newGuestName = ""
                                                statusNote = "Added guest ${guest.displayName} (${guest.id})."
                                                tick++
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SetupTab.MEMORY -> {
                    if (isGuestLocked) {
                        item {
                            GlassCard(accent = RoseColors.UltronCrimson, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("PRIVATE DATA LOCKED", color = RoseColors.UltronCrimson, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Guest Lock is active. Workspace files, memories, learned apps, backups, and Termux self-editing require Owner verification.",
                                        color = RoseColors.TextSecondary,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    StudioBtn("Unlock Owner", RoseColors.UltronCrimson) { onRequestUnlockOwner() }
                                }
                            }
                        }
                    } else {
                        // Saved Workspace Files (created HTML/CSS/JS pages & skills!)
                        item {
                            GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("WORKSPACE FILES (${workspaceFiles.size})", color = RoseColors.JarvisGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    if (workspaceFiles.isEmpty()) {
                                        Text("Ask JARVIS in Talk: \"Build a dark sci-fi landing page\" — ROSE will save real files here & preview them!", color = RoseColors.TextMuted, fontSize = 10.5.sp)
                                    } else {
                                        workspaceFiles.take(15).forEach { f ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(f.relativePath, color = RoseColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                                    Text("${f.sizeBytes} bytes", color = RoseColors.TextMuted, fontSize = 9.5.sp)
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    if (f.isHtml) {
                                                        StudioBtn("Preview", RoseColors.FridayCyan) { onPreviewFile(f.relativePath) }
                                                    }
                                                    StudioBtn("Save↓", RoseColors.Success) {
                                                        scope.launch {
                                                            val res = withContext(Dispatchers.IO) { app.workspaceStore.exportToDownloads(f.relativePath) }
                                                            statusNote = res.fold(
                                                                onSuccess = { "Exported to $it" },
                                                                onFailure = { it.message ?: "Export failed" }
                                                            )
                                                        }
                                                    }
                                                    StudioBtn("Del", RoseColors.UltronCrimson) {
                                                        scope.launch {
                                                            withContext(Dispatchers.IO) { app.workspaceStore.deleteFile(f.relativePath) }
                                                            app.notifyWorkspaceChanged()
                                                            tick++
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Portable No-Secret Backup & Restore
                        item {
                            GlassCard(accent = RoseColors.Success, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("PORTABLE BACKUP (NO SECRETS)", color = RoseColors.Success, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Exports memories, learned apps, lessons, profiles, and Marketplace state as JSON. API keys are never included.",
                                        color = RoseColors.TextMuted,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StudioBtn("Save File…", RoseColors.Success) {
                                            safExportLauncher.launch("rose-backup.json")
                                        }
                                        StudioBtn("Load File…", RoseColors.JarvisGold) {
                                            safImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StudioBtn("Downloads", RoseColors.Success) {
                                            scope.launch {
                                                val msg = withContext(Dispatchers.IO) {
                                                    val bundle = app.db.exportBackupBundle(app.marketplace.listAll())
                                                    val json = RoseBackupCodec.encode(bundle)
                                                    val saved = app.workspaceStore.writeFile("rose-backup.json", json)
                                                    saved.fold(
                                                        onSuccess = {
                                                            val dl = app.workspaceStore.exportToDownloads("rose-backup.json")
                                                            dl.fold(
                                                                onSuccess = { path -> "Backup saved to $path (no API keys included)." },
                                                                onFailure = { "Saved rose-backup.json to workspace (Downloads export failed: ${it.message})." }
                                                            )
                                                        },
                                                        onFailure = { "Backup save failed: ${it.message}" }
                                                    )
                                                }
                                                app.notifyWorkspaceChanged()
                                                statusNote = msg
                                                tick++
                                            }
                                        }
                                        StudioBtn("Copy JSON", RoseColors.FridayCyan) {
                                            scope.launch {
                                                val json = withContext(Dispatchers.IO) {
                                                    RoseBackupCodec.encode(app.db.exportBackupBundle(app.marketplace.listAll()))
                                                }
                                                app.systemBridge.writeClipboard("ROSE Backup (No Secrets)", json)
                                                statusNote = "Copied portable JSON backup (${json.length} chars) to clipboard."
                                            }
                                        }
                                        StudioBtn("Restore Clip", RoseColors.JarvisGold) {
                                            val raw = app.systemBridge.readClipboard()
                                            if (raw.isBlank()) {
                                                statusNote = "Clipboard is empty — copy a rose-backup.json first."
                                            } else {
                                                scope.launch {
                                                    val outcome = withContext(Dispatchers.IO) {
                                                        RoseBackupCodec.decode(raw).map { bundle ->
                                                            val summary = app.db.importBackupBundle(bundle)
                                                            val exts = app.db.listExtensions()
                                                            if (exts.isNotEmpty()) app.marketplace.replaceAll(exts)
                                                            app.selfImprovement.replaceAll(app.db.listLessons(limit = 200))
                                                            app.db.logSecurityEvent("BACKUP_RESTORE", summary.take(120))
                                                            summary
                                                        }
                                                    }
                                                    statusNote = outcome.fold(
                                                        onSuccess = { it },
                                                        onFailure = { "Restore rejected: ${it.message}" }
                                                    )
                                                    tick++
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Termux Safe Self-Edit Branch with Diff & Revert Actions
                        item {
                            GlassCard(accent = RoseColors.FridayCyan, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("TERMUX SAFE SELF-EDIT BRANCH", color = RoseColors.FridayCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(app.termuxBridge.selfEditScript(), color = RoseColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StudioBtn("Copy Script", RoseColors.FridayCyan) {
                                            app.systemBridge.writeClipboard("ROSE Self-Edit", app.termuxBridge.selfEditScript())
                                            statusNote = "Copied safe git-branch script to clipboard."
                                        }
                                        StudioBtn("Status & Diff", RoseColors.JarvisGold) {
                                            onRunTermuxCommand(app.termuxBridge.statusAndDiffCommand())
                                        }
                                        StudioBtn("Revert Changes", RoseColors.UltronCrimson) {
                                            onRunTermuxCommand(app.termuxBridge.revertSelfEditCommand())
                                        }
                                    }
                                    Text(
                                        "Diff & Revert open ULTRON's Biometric/PIN gate in Talk and stream real Termux output back.",
                                        color = RoseColors.TextMuted,
                                        fontSize = 9.5.sp
                                    )
                                }
                            }
                        }

                        item {
                            GlassCard(accent = RoseColors.UltronCrimson, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("MEMORIES (${memories.size}) • LEARNED APPS (${learnedApps.size})", color = RoseColors.UltronCrimson, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    memories.take(8).forEach { m ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("• ${m.content}", color = RoseColors.TextPrimary, fontSize = 10.5.sp, modifier = Modifier.weight(1f).padding(end = 6.dp))
                                            StudioBtn("×", RoseColors.UltronCrimson) {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) { app.db.deleteMemory(m.id) }
                                                    statusNote = "Deleted memory."
                                                    tick++
                                                }
                                            }
                                        }
                                    }
                                    if (memories.isEmpty()) Text("Say 'Remember ...' in Talk tab to save notes.", color = RoseColors.TextMuted, fontSize = 10.sp)
                                    Spacer(Modifier.height(6.dp))
                                    learnedApps.take(6).forEach { a ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "• ${a.appLabel} (${a.visitCount}x): ${a.knownElements.take(4).joinToString()}",
                                                color = RoseColors.TextMuted,
                                                fontSize = 10.sp,
                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                            )
                                            StudioBtn("×", RoseColors.UltronCrimson) {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) { app.db.deleteLearnedApp(a.packageName) }
                                                    statusNote = "Removed learned map for ${a.appLabel}."
                                                    tick++
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text("Self-Improvement Lessons (${lessons.size}):", color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    lessons.take(4).forEach { l -> Text("• ${l.problem} → ${l.improvement}", color = RoseColors.TextMuted, fontSize = 10.sp) }
                                    Spacer(Modifier.height(6.dp))
                                    Text("Security Log (${secEvents.size}):", color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    secEvents.take(5).forEach { s -> Text("• [${s.eventType}] ${s.detail}", color = RoseColors.TextMuted, fontSize = 10.sp) }
                                }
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
            .padding(horizontal = 9.dp, vertical = 6.dp)
    )
}
