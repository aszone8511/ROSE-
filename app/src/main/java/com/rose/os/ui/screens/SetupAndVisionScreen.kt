package com.rose.os.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.security.UserProfile
import com.rose.os.core.storage.RoseBackupCodec
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.storage.LearnedAppStructure
import com.rose.os.platform.storage.MemoryRecord
import com.rose.os.platform.storage.SecurityEventRecord
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.platform.voice.RoseVoiceService
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseSegmentedBar
import com.rose.os.ui.screens.studio.studioAiTabContent
import com.rose.os.ui.screens.studio.studioMemoryTabContent
import com.rose.os.ui.screens.studio.studioPhoneTabContent
import com.rose.os.ui.screens.studio.studioVoiceTabContent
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
    isGuestLocked: Boolean = false,
    onActiveUserChanged: (UserProfile) -> Unit,
    onRequestUnlockOwner: () -> Unit = {},
    onOpenLockOverlay: () -> Unit,
    onToggleWakeService: () -> Unit,
    onPreviewFile: (String) -> Unit,
    onSummarizeNotifications: (String) -> Unit,
    onRunTermuxCommand: (String) -> Unit = {},
    onOpenEvolutionLab: (() -> Unit)? = null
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
    var expandedProviderId by remember { mutableStateOf<String?>(null) }
    var expandedMemorySection by remember { mutableStateOf("files") }
    var showCameraPreview by remember { mutableStateOf(false) }
    var visionPrompt by remember { mutableStateOf("Describe what you see clearly in 2-3 sentences.") }
    var visionResult by remember { mutableStateOf<String?>(null) }
    var visionBusy by remember { mutableStateOf(false) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var newGuestName by remember { mutableStateOf("") }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var diagNotes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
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
            .padding(bottom = 84.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CONTROL STUDIO", color = RoseColors.RosePrimary, style = MaterialTheme.typography.headlineSmall)
            LuminousBadge(
                text = if (readyCount > 0) "$readyCount AI SAVED" else "NO AI KEY",
                color = if (readyCount > 0) RoseColors.Success else RoseColors.Warning,
                pulsing = readyCount == 0
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(statusNote, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        app.vault.lastVaultWarning?.let { warn ->
            Text("⚠ $warn", color = RoseColors.Warning, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(10.dp))

        RoseSegmentedBar(
            items = SetupTab.entries,
            selectedItem = activeTab,
            labelFor = { it.label },
            accentFor = {
                when (it) {
                    SetupTab.AI -> RoseColors.FridayCyan
                    SetupTab.PHONE -> RoseColors.Success
                    SetupTab.VOICE -> RoseColors.JarvisGold
                    SetupTab.MEMORY -> RoseColors.RosePrimary
                }
            },
            onSelect = { activeTab = it }
        )

        Spacer(Modifier.height(10.dp))

        val agentConfigs by app.modelRegistry.agentConfigsFlow.collectAsState()
        var expandedAgentId by remember { mutableStateOf<String?>(null) }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (activeTab) {
                SetupTab.AI -> studioAiTabContent(
                    app = app,
                    scope = scope,
                    cachedProviders = cachedProviders,
                    preferredId = preferredId,
                    smartKey = smartKey,
                    onSmartKeyChange = { smartKey = it },
                    smartBusy = smartBusy,
                    onSmartBusyChange = { smartBusy = it },
                    modelsMap = modelsMap,
                    onModelsMapChange = { modelsMap = it },
                    testResultMap = testResultMap,
                    onTestResultMapChange = { testResultMap = it },
                    expandedProviderId = expandedProviderId,
                    onToggleProviderExpand = { id -> expandedProviderId = if (expandedProviderId == id) null else id },
                    tick = tick,
                    onBumpTick = { tick++ },
                    onStatusNote = { statusNote = it },
                    agentConfigs = agentConfigs,
                    expandedAgentId = expandedAgentId,
                    onToggleAgentExpand = { id -> expandedAgentId = if (expandedAgentId == id) null else id },
                    onOpenEvolutionLab = onOpenEvolutionLab
                )

                SetupTab.PHONE -> studioPhoneTabContent(
                    app = app,
                    scope = scope,
                    lifecycleOwner = lifecycleOwner,
                    isGuestLocked = isGuestLocked,
                    accConnected = accConnected,
                    notifConnected = notifConnected,
                    hasMicPerm = hasMicPerm,
                    hasCameraPerm = hasCameraPerm,
                    wakeRunning = wakeRunning,
                    canDrawOverlays = canDrawOverlays,
                    ignoringBattery = ignoringBattery,
                    termuxInstalled = termuxInstalled,
                    capturedNotes = capturedNotes,
                    showCameraPreview = showCameraPreview,
                    onToggleCameraPreview = { showCameraPreview = !showCameraPreview },
                    visionPrompt = visionPrompt,
                    onVisionPromptChange = { visionPrompt = it },
                    visionResult = visionResult,
                    onVisionResultChange = { visionResult = it },
                    visionBusy = visionBusy,
                    onVisionBusyChange = { visionBusy = it },
                    imageCaptureRef = imageCaptureRef,
                    onImageCaptureRef = { imageCaptureRef = it },
                    diagNotes = diagNotes,
                    onUpdateDiag = { k, v -> diagNotes = diagNotes + (k to v) },
                    onRequestPerms = { permLauncher.launch(it) },
                    onToggleWakeService = onToggleWakeService,
                    onOpenLockOverlay = onOpenLockOverlay,
                    onSummarizeNotifications = onSummarizeNotifications,
                    onRunTermuxCommand = onRunTermuxCommand,
                    onStatusNote = { statusNote = it }
                )

                SetupTab.VOICE -> studioVoiceTabContent(
                    app = app,
                    scope = scope,
                    isGuestLocked = isGuestLocked,
                    activeUser = activeUser,
                    users = users,
                    hasMicPerm = hasMicPerm,
                    isRecordingVoice = isRecordingVoice,
                    onRecordingChange = { isRecordingVoice = it },
                    newGuestName = newGuestName,
                    onNewGuestNameChange = { newGuestName = it },
                    onActiveUserChanged = onActiveUserChanged,
                    onRequestUnlockOwner = onRequestUnlockOwner,
                    onRequestMicPerm = { permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
                    onBumpTick = { tick++ },
                    onStatusNote = { statusNote = it }
                )

                SetupTab.MEMORY -> studioMemoryTabContent(
                    app = app,
                    scope = scope,
                    isGuestLocked = isGuestLocked,
                    workspaceFiles = workspaceFiles,
                    memories = memories,
                    learnedApps = learnedApps,
                    lessons = lessons,
                    secEvents = secEvents,
                    expandedSection = expandedMemorySection,
                    onToggleSection = { sec -> expandedMemorySection = if (expandedMemorySection == sec) "" else sec },
                    onRequestUnlockOwner = onRequestUnlockOwner,
                    onPreviewFile = onPreviewFile,
                    onSafExport = { safExportLauncher.launch("rose-backup.json") },
                    onSafImport = { safImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onRunTermuxCommand = onRunTermuxCommand,
                    onBumpTick = { tick++ },
                    onStatusNote = { statusNote = it }
                )
            }
        }
    }
}
