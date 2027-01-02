package com.rose.os

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.orchestrator.TaskRunState
import com.rose.os.core.orchestrator.TaskRunStep
import com.rose.os.core.orchestrator.TaskStepStatus
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.launcher.InstalledApp
import com.rose.os.platform.lock.LockScreenActivity
import com.rose.os.platform.termux.TermuxResultReceiver
import com.rose.os.platform.voice.RoseVoiceService
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.HtmlPreviewOverlay
import com.rose.os.ui.components.RoseSegmentedBar
import com.rose.os.ui.components.SciFiBackdrop
import com.rose.os.ui.screens.CoreAgentWorkspaceScreen
import com.rose.os.ui.screens.GalaxyStructureScreen
import com.rose.os.ui.screens.HomeLauncherScreen
import com.rose.os.ui.screens.MarketplaceScreen
import com.rose.os.ui.screens.SetupAndVisionScreen
import com.rose.os.ui.screens.UiChatEntry
import com.rose.os.ui.screens.evolution.EvolutionLabScreen
import com.rose.os.ui.screens.office.OfficeScreen
import com.rose.os.ui.RoseMainViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rose.os.core.communication.RoseResponseComposer
import com.rose.os.ui.theme.LocalReducedMotion
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseMotion
import com.rose.os.ui.theme.RoseTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

private enum class RoseNav(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    TALK("Talk", Icons.Rounded.AutoAwesome),
    WORLD("World", Icons.Rounded.Hub),
    STUDIO("Studio", Icons.Rounded.Tune)
}

private enum class WorldSubTab(val label: String) {
    OFFICE("Office"),
    GALAXY("Topology"),
    MARKET("Marketplace")
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RoseApplication

        setContent {
            RoseTheme {
                RoseOsShell(
                    app = app,
                    onOpenLockOverlay = { startActivity(Intent(this, LockScreenActivity::class.java)) },
                    onToggleVoiceService = {
                        if (RoseVoiceService.serviceRunning.value) {
                            startService(Intent(this, RoseVoiceService::class.java).setAction(RoseVoiceService.ACTION_STOP))
                        } else {
                            runCatching {
                                ContextCompat.startForegroundService(this, Intent(this, RoseVoiceService::class.java))
                            }
                        }
                    },
                    onRequestBiometric = { reason, onDone ->
                        authenticateSensitiveAction(reason, onDone)
                    }
                )
            }
        }
    }

    private fun authenticateSensitiveAction(reason: String, onDone: (Boolean, String) -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onDone(false, "Set up a screen lock (PIN, pattern, or fingerprint) in Android Settings to approve sensitive actions.")
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onDone(true, "Owner verified.")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onDone(false, errString.toString())
                }

                override fun onAuthenticationFailed() {
                    // Wait for retry or cancel
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ULTRON Security Gate")
            .setSubtitle("Approve: ${reason.take(48)}")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun RoseOsShell(
    app: RoseApplication,
    onOpenLockOverlay: () -> Unit,
    onToggleVoiceService: () -> Unit,
    onRequestBiometric: (String, (Boolean, String) -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val statuses by app.registry.statusesFlow.collectAsState()
    val providers by app.cachedProviders.collectAsState()
    val preferredId by app.preferredProviderId.collectAsState()
    val isListening by app.voiceEngine.isListening.collectAsState()
    val rmsLevel by app.voiceEngine.rmsLevel.collectAsState()
    val voiceError by app.voiceEngine.voiceError.collectAsState()
    val wakeRunning by RoseVoiceService.serviceRunning.collectAsState()
    val wakeStatus by RoseVoiceService.statusText.collectAsState()
    val pendingPreviewPath by app.pendingPreviewPath.collectAsState()
    val workspaceRev by app.workspaceRevision.collectAsState()
    val termuxResult by TermuxResultReceiver.lastResult.collectAsState()
    val isGuestLocked by app.isGuestLocked.collectAsState()

    val vm: RoseMainViewModel = viewModel()
    val activePlan by vm.activePlan.collectAsState()
    var currentNav by remember { mutableStateOf(RoseNav.HOME) }
    var worldTab by remember { mutableStateOf(WorldSubTab.OFFICE) }
    var selectedCore by remember { mutableStateOf(CoreAgentId.ROSE) }
    var speakReplies by remember { mutableStateOf(app.vault.getString("speak_replies", "true") != "false") }

    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var workspaceFiles by remember { mutableStateOf<List<WorkspaceFileInfo>>(emptyList()) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var freeStorageGb by remember { mutableDoubleStateOf(0.0) }
    var lastSeenTermuxMs by remember { mutableLongStateOf(0L) }

    var activeUser by remember {
        mutableStateOf(app.activeOwnerProfile())
    }
    val effectiveUser = if (isGuestLocked) app.restrictedGuestProfile() else activeUser

    var activeTask by remember { mutableStateOf<TaskRunState?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    val steeringInbox = remember { Collections.synchronizedList(mutableListOf<String>()) }

    var previewState by remember { mutableStateOf<Pair<String, String>?>(null) }
    var previewStatus by remember { mutableStateOf<String?>(null) }
    var showEvolutionLab by remember { mutableStateOf(false) }

    var nextId by remember { mutableLongStateOf(2L) }
    var guestSessionStartId by remember { mutableLongStateOf(Long.MAX_VALUE) }
    val chatEntries = remember { mutableStateListOf<UiChatEntry>() }

    LaunchedEffect(isGuestLocked) {
        guestSessionStartId = if (isGuestLocked) nextId else Long.MAX_VALUE
    }

    LaunchedEffect(workspaceRev) {
        workspaceFiles = withContext(Dispatchers.IO) { app.workspaceStore.listFiles() }
    }

    fun openPreviewForPath(path: String) {
        scope.launch {
            val bundled = withContext(Dispatchers.IO) { app.workspaceStore.buildBundledHtml(path) }
            bundled.onSuccess { html ->
                previewStatus = null
                previewState = path to html
            }.onFailure { err ->
                chatEntries.add(
                    UiChatEntry(
                        id = nextId++,
                        fromUser = false,
                        agentId = CoreAgentId.ULTRON,
                        title = "PREVIEW ERROR",
                        text = err.message ?: "Could not open $path.",
                        badge = "CHECK"
                    )
                )
            }
        }
    }

    LaunchedEffect(pendingPreviewPath) {
        val path = pendingPreviewPath ?: return@LaunchedEffect
        openPreviewForPath(path)
        app.consumePreviewRequest()
    }

    fun stopActiveTask(announce: Boolean = true) {
        val wasRunning = activeJob?.isActive == true
        activeJob?.cancel()
        activeJob = null
        steeringInbox.clear()
        activeTask = null
        app.voiceEngine.stopSpeaking()
        if (wasRunning && announce) {
            chatEntries.add(
                UiChatEntry(
                    id = nextId++,
                    fromUser = false,
                    agentId = CoreAgentId.ULTRON,
                    title = "TASK HALTED",
                    text = "Stopped the active task right away.",
                    badge = "STOPPED"
                )
            )
            app.registry.resetAllToIdle()
        }
    }

    fun handlePrompt(
        raw: String,
        fromVoice: Boolean = false,
        forcedCore: CoreAgentId? = null,
        strongAuthConfirmed: Boolean = false
    ) {
        val text = raw.trim()
        if (text.isBlank()) return
        val lower = text.lowercase()

        if (activeJob?.isActive == true) {
            if (lower in setOf("stop", "cancel", "abort", "halt", "stop it")) {
                stopActiveTask(announce = true)
                return
            }
            steeringInbox.add(text)
            val prev = activeTask
            if (prev != null) {
                val steerStep = TaskRunStep(
                    id = "steer-ui-${System.currentTimeMillis()}",
                    label = "Queued live steering",
                    status = TaskStepStatus.STEER,
                    detail = text.take(100)
                )
                activeTask = prev.copy(
                    steps = prev.steps + steerStep,
                    steeringCount = prev.steeringCount + 1,
                    phase = "Applying live update..."
                )
            }
            chatEntries.add(
                UiChatEntry(
                    id = nextId++,
                    fromUser = true,
                    agentId = activeTask?.activeCore ?: selectedCore,
                    title = "${effectiveUser.displayName.uppercase()} · LIVE STEER",
                    text = text,
                    badge = "STEER"
                )
            )
            currentNav = RoseNav.TALK
            return
        }

        if (lower.contains("whole structure") || lower.contains("show galaxy") || lower.contains("show structure")) {
            worldTab = WorldSubTab.GALAXY
            currentNav = RoseNav.WORLD
            return
        }
        if (lower.contains("open the office") || lower.contains("open office") || lower.contains("virtual office")) {
            worldTab = WorldSubTab.OFFICE
            currentNav = RoseNav.WORLD
            return
        }
        if (lower.contains("open marketplace") || lower.contains("open market")) {
            worldTab = WorldSubTab.MARKET
            currentNav = RoseNav.WORLD
            return
        }

        if (forcedCore != null) selectedCore = forcedCore
        val userTitle = effectiveUser.displayName.uppercase()
        val guestSnapshot = isGuestLocked
        val ownerIdSnapshot = effectiveUser.id
        chatEntries.add(UiChatEntry(nextId++, true, CoreAgentId.ROSE, userTitle, text))
        scope.launch(Dispatchers.IO) {
            app.db.saveChatMessage(
                fromUser = true,
                agentName = "ROSE",
                title = userTitle,
                body = text,
                badge = null,
                planSteps = emptyList(),
                isGuest = guestSnapshot,
                sessionOwnerId = ownerIdSnapshot
            )
        }

        currentNav = RoseNav.TALK
        steeringInbox.clear()

        val initialDecision = app.orchestrator().classifyIntent(text)
        val routedCore = forcedCore ?: initialDecision.handler
        val runId = "run-${System.currentTimeMillis()}"
        activeTask = TaskRunState(
            runId = runId,
            prompt = text,
            activeCore = routedCore,
            departmentName = initialDecision.department.shortName,
            phase = "Starting...",
            steps = listOf(
                TaskRunStep("start", "Received request", TaskStepStatus.RUNNING, text.take(80))
            )
        )

        activeJob = scope.launch {
            try {
                val result = app.orchestrator().handleMessage(
                    prompt = text,
                    speaker = effectiveUser,
                    strongAuthConfirmed = strongAuthConfirmed,
                    preferredCore = forcedCore,
                    drainSteering = {
                        synchronized(steeringInbox) {
                            val copy = steeringInbox.toList()
                            steeringInbox.clear()
                            copy
                        }
                    },
                    onProgress = { step ->
                        val cur = activeTask ?: return@handleMessage
                        val updatedSteps = cur.steps.toMutableList()
                        val existingIdx = updatedSteps.indexOfFirst { it.id == step.id }
                        if (existingIdx >= 0) updatedSteps[existingIdx] = step else updatedSteps.add(step)
                        activeTask = cur.copy(steps = updatedSteps, phase = step.label)
                    },
                    onPlanCreated = { plan ->
                        vm.setActivePlan(plan)
                    }
                )
                selectedCore = result.routedTo
                app.selfImprovement.lessons().firstOrNull()?.let { lesson ->
                    withContext(Dispatchers.IO) { app.db.saveLesson(lesson) }
                }
                if (result.savedFiles.isNotEmpty()) {
                    app.notifyWorkspaceChanged()
                }
                val cleanBody = RoseResponseComposer.composeUserReply(result.replyText)
                val badge = when {
                    result.needsConfirmation -> "AUTH"
                    result.fallbackUsed -> "FALLBACK"
                    result.ultronAudit.approved -> "VERIFIED"
                    else -> "CHECK"
                }
                chatEntries.add(
                    UiChatEntry(
                        id = nextId++,
                        fromUser = false,
                        agentId = CoreAgentId.ROSE,
                        title = "ROSE",
                        text = cleanBody,
                        badge = badge,
                        planSteps = result.planSteps,
                        traceMessages = result.traceMessages,
                        animateTyping = true,
                        savedFiles = result.savedFiles,
                        previewHtmlPath = result.previewHtmlPath,
                        pendingConfirmPrompt = result.pendingPrompt,
                        usedModelLabel = result.usedModelLabel,
                        fallbackUsed = result.fallbackUsed
                    )
                )
                withContext(Dispatchers.IO) {
                    app.db.saveChatMessage(
                        fromUser = false,
                        agentName = "ROSE",
                        title = "ROSE",
                        body = cleanBody,
                        badge = badge,
                        planSteps = result.planSteps,
                        savedFiles = result.savedFiles,
                        previewHtmlPath = result.previewHtmlPath,
                        isGuest = guestSnapshot,
                        sessionOwnerId = ownerIdSnapshot
                    )
                }
                if (fromVoice) {
                    app.onWakeReplyListener?.invoke(CoreAgentId.ROSE, cleanBody)
                }
                if (speakReplies) {
                    app.voiceEngine.speak(cleanBody)
                }
            } catch (_: CancellationException) {
                // Already handled cleanly in stopActiveTask()
            } finally {
                activeTask = null
                activeJob = null
            }
        }
    }

    LaunchedEffect(termuxResult?.receivedAtMs) {
        val res = termuxResult ?: return@LaunchedEffect
        if (res.receivedAtMs <= lastSeenTermuxMs) return@LaunchedEffect
        lastSeenTermuxMs = res.receivedAtMs
        val body = buildString {
            appendLine("Exit code: ${res.exitCode}")
            if (res.stdout.isNotBlank()) appendLine("stdout:\n${res.stdout.trim().take(2000)}")
            if (res.stderr.isNotBlank()) appendLine("stderr:\n${res.stderr.trim().take(1200)}")
            if (res.stdout.isBlank() && res.stderr.isBlank()) appendLine("(no output returned)")
        }.trim()
        val badge = if (res.exitCode == 0) "EXIT 0" else "EXIT ${res.exitCode}"
        chatEntries.add(
            UiChatEntry(
                id = nextId++,
                fromUser = false,
                agentId = CoreAgentId.ROSE,
                title = "TERMUX RESULT",
                text = body,
                badge = badge
            )
        )
        withContext(Dispatchers.IO) {
            app.db.saveChatMessage(false, "ROSE", "TERMUX RESULT", body, badge, emptyList(), isGuest = isGuestLocked, sessionOwnerId = effectiveUser.id)
        }
    }

    DisposableEffect(effectiveUser) {
        app.onWakeCommandReceived = { core, cmd ->
            handlePrompt(cmd, fromVoice = true, forcedCore = core)
        }
        app.onBackgroundStopCommand = {
            stopActiveTask(announce = true)
        }
        onDispose {
            app.onWakeCommandReceived = null
            app.onBackgroundStopCommand = null
        }
    }

    LaunchedEffect(Unit) {
        val loadedUser = withContext(Dispatchers.IO) { runCatching { app.activeOwnerProfile() }.getOrNull() }
        val loadedApps = withContext(Dispatchers.IO) { app.appLauncher.loadInstalledApps() }
        val bat = withContext(Dispatchers.IO) { app.systemBridge.batteryPercent() }
        val free = withContext(Dispatchers.IO) { app.systemBridge.freeStorageGb() }
        val savedChat = withContext(Dispatchers.IO) { runCatching { app.db.listChatMessages(40, includeGuest = false) }.getOrDefault(emptyList()) }

        if (loadedUser != null) activeUser = loadedUser
        installedApps = loadedApps
        batteryPercent = bat
        freeStorageGb = free
        if (savedChat.isNotEmpty()) {
            savedChat.forEach { m ->
                chatEntries.add(
                    UiChatEntry(
                        id = m.id,
                        fromUser = m.fromUser,
                        agentId = CoreAgentId.ROSE,
                        title = if (m.fromUser) m.title else "ROSE",
                        text = m.body,
                        badge = m.badge,
                        planSteps = m.planSteps,
                        animateTyping = false,
                        savedFiles = m.savedFiles,
                        previewHtmlPath = m.previewHtmlPath
                    )
                )
            }
            app.orchestrator().seedConversationHistory(
                savedChat.takeLast(16).map { m ->
                    ChatMessage(role = if (m.fromUser) "user" else "assistant", content = m.body)
                }
            )
            nextId = savedChat.maxOf { it.id } + 1L
        } else {
            val welcomeName = (if (isGuestLocked) app.restrictedGuestProfile() else (loadedUser ?: activeUser)).displayName
            chatEntries.add(
                UiChatEntry(
                    id = 1L,
                    fromUser = false,
                    agentId = CoreAgentId.ROSE,
                    title = "ROSE OS · HELIX v9.0",
                    text = "Welcome back, **$welcomeName**. **Helix v9.0** is online:\n- **Single-voice ROSE** interface with collapsible behind-the-scenes agent traces\n- **Per-agent model routing** & recorded fallbacks in Studio → AI Brain\n- **Multi-step DAG planner** with live Office Tasks & independent verification\n- **Silent standby wake** (zero repeating beeps), **Floating Overlay Orb**, and **Quick Settings tile**\n- **Operations Workspace** & **Real-Telemetry Topology** under World",
                    badge = "ONLINE",
                    animateTyping = true
                )
            )
        }
    }

    val targetAccent = RoseColors.accentFor(
        when (currentNav) {
            RoseNav.WORLD -> when (worldTab) {
                WorldSubTab.OFFICE -> CoreAgentId.JARVIS
                WorldSubTab.GALAXY -> CoreAgentId.ROSE
                WorldSubTab.MARKET -> CoreAgentId.FRIDAY
            }
            else -> selectedCore
        }
    )
    val coreAccent by animateColorAsState(
        targetAccent,
        tween(if (reducedMotion) 0 else RoseMotion.AccentTransitionMs),
        label = "os-accent"
    )
    val readyProviders = providers.filter { it.apiKey.isNotBlank() }
    val activeProvider = readyProviders.firstOrNull { it.id == preferredId } ?: readyProviders.minByOrNull { it.priority }
    val isBusy = activeTask != null
    val topProactive = remember(batteryPercent, freeStorageGb, readyProviders.size, effectiveUser.displayName, wakeRunning) {
        app.proactiveSuggestions(effectiveUser.displayName, batteryPercent, freeStorageGb).firstOrNull()
    }

    SciFiBackdrop(
        accent = coreAccent,
        isActive = isBusy,
        isListening = isListening || wakeRunning
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isWide = maxWidth >= 600.dp

            val contentArea: @Composable (Modifier) -> Unit = { mod ->
                Column(modifier = mod.fillMaxSize()) {
                    if (isGuestLocked) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(RoseColors.UltronCrimson.copy(alpha = 0.22f))
                                .border(0.9.dp, RoseColors.UltronCrimson.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                                .clickable {
                                    onRequestBiometric("Unlock Owner session") { ok, msg ->
                                        scope.launch(Dispatchers.IO) {
                                            app.db.logSecurityEvent(
                                                if (ok) "OWNER_UNLOCK" else "UNLOCK_FAILED",
                                                "Guest lock banner ($msg)"
                                            )
                                        }
                                        if (ok) app.unlockOwnerSession()
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text(
                                "GUEST LOCK ACTIVE · Private files, memory & Termux blocked · Tap to verify",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 10.5.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AnimatedContent(
                            targetState = currentNav,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                } else {
                                    (fadeIn(tween(RoseMotion.StandardMs)) + slideInVertically(tween(RoseMotion.StandardMs, easing = RoseMotion.EaseOutExpo)) { it / 28 }) togetherWith
                                        fadeOut(tween(RoseMotion.FastMs))
                                }
                            },
                            label = "nav-content"
                        ) { nav ->
                            when (nav) {
                                RoseNav.HOME -> HomeLauncherScreen(
                                    installedApps = installedApps,
                                    appLauncher = app.appLauncher,
                                    vault = app.vault,
                                    activeCore = selectedCore,
                                    coreState = statuses[selectedCore.nodeId]?.state ?: AgentRuntimeState.IDLE,
                                    batteryPercent = batteryPercent,
                                    freeStorageGb = freeStorageGb,
                                    activeAgentCount = app.registry.activeCount(),
                                    aiReadyCount = readyProviders.size,
                                    isListening = isListening,
                                    wakeServiceRunning = wakeRunning,
                                    rmsLevel = rmsLevel,
                                    voiceError = voiceError,
                                    proactiveHint = topProactive,
                                    onLaunchApp = { app.appLauncher.launchPackage(it.packageName) },
                                    onVoiceTap = { app.voiceEngine.startSingleListen { heard -> handlePrompt(heard, fromVoice = true) } },
                                    onToggleWakeService = onToggleVoiceService,
                                    onOpenLockOverlay = onOpenLockOverlay,
                                    onOpenAgentChat = { currentNav = RoseNav.TALK },
                                    onOpenAiSetup = { currentNav = RoseNav.STUDIO },
                                    onProactiveAction = { hint ->
                                        if (hint.actionPrompt == "OPEN_AI_SETUP") currentNav = RoseNav.STUDIO
                                        else handlePrompt(hint.actionPrompt)
                                    }
                                )

                                RoseNav.TALK -> CoreAgentWorkspaceScreen(
                                    registry = app.registry,
                                    selectedCore = selectedCore,
                                    onSelectCore = { selectedCore = it },
                                    activeUser = effectiveUser,
                                    chatEntries = if (isGuestLocked) {
                                        listOf(
                                            UiChatEntry(
                                                id = -1L,
                                                fromUser = false,
                                                agentId = CoreAgentId.ULTRON,
                                                title = "GUEST MODE · ISOLATED SESSION",
                                                text = "Owner chat history, private files, notifications, memory, and Termux tools are hidden and blocked until the owner unlocks with Biometric/PIN.",
                                                badge = "LOCKED"
                                            )
                                        ) + chatEntries.filter { it.id >= guestSessionStartId }
                                    } else {
                                        chatEntries
                                    },
                                    activeTask = activeTask,
                                    isBusy = isBusy,
                                    isListening = isListening,
                                    wakeServiceRunning = wakeRunning,
                                    wakeStatusText = wakeStatus,
                                    rmsLevel = rmsLevel,
                                    speakReplies = speakReplies,
                                    onToggleSpeak = {
                                        speakReplies = !speakReplies
                                        app.setSpeakRepliesEnabled(speakReplies)
                                    },
                                    onToggleWakeService = onToggleVoiceService,
                                    onClearChat = {
                                        if (!isGuestLocked) {
                                            chatEntries.clear()
                                            scope.launch(Dispatchers.IO) { app.db.clearChatMessages() }
                                        }
                                    },
                                    onCopyText = { text ->
                                        app.systemBridge.writeClipboard("ROSE Message", text)
                                    },
                                    activeProvider = activeProvider,
                                    readyProviders = readyProviders,
                                    onSwitchProvider = { app.setPreferredProvider(it) },
                                    onOpenAiSetup = { currentNav = RoseNav.STUDIO },
                                    onSendPrompt = { handlePrompt(it, fromVoice = false) },
                                    onStopActiveTask = { stopActiveTask(announce = true) },
                                    onPreviewFile = { openPreviewForPath(it) },
                                    onExportFile = { path ->
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) { app.workspaceStore.exportToDownloads(path) }
                                            chatEntries.add(
                                                UiChatEntry(
                                                    id = nextId++,
                                                    fromUser = false,
                                                    agentId = CoreAgentId.FRIDAY,
                                                    title = "FILE EXPORT",
                                                    text = res.fold(
                                                        onSuccess = { "Saved to $it — open it in your Files app or Chrome!" },
                                                        onFailure = { "Export failed: ${it.message}" }
                                                    ),
                                                    badge = if (res.isSuccess) "OK" else "CHECK"
                                                )
                                            )
                                        }
                                    },
                                    onDeleteFile = { path ->
                                        scope.launch(Dispatchers.IO) {
                                            if (app.workspaceStore.deleteFile(path)) {
                                                app.notifyWorkspaceChanged()
                                            }
                                        }
                                    },
                                    workspaceFiles = if (isGuestLocked) emptyList() else workspaceFiles,
                                    onConfirmSensitivePrompt = { confirmPrompt ->
                                        onRequestBiometric(confirmPrompt) { ok, msg ->
                                            scope.launch(Dispatchers.IO) {
                                                app.db.logSecurityEvent(
                                                    if (ok) "SENSITIVE_AUTH_OK" else "SENSITIVE_AUTH_FAIL",
                                                    "${confirmPrompt.take(80)} ($msg)"
                                                )
                                            }
                                            if (ok) {
                                                for (i in chatEntries.indices) {
                                                    if (chatEntries[i].pendingConfirmPrompt == confirmPrompt) {
                                                        chatEntries[i] = chatEntries[i].copy(pendingConfirmPrompt = null)
                                                    }
                                                }
                                                handlePrompt(confirmPrompt, strongAuthConfirmed = true)
                                            } else {
                                                chatEntries.add(
                                                    UiChatEntry(
                                                        id = nextId++,
                                                        fromUser = false,
                                                        agentId = CoreAgentId.ULTRON,
                                                        title = "AUTH CANCELLED",
                                                        text = msg,
                                                        badge = "BLOCKED"
                                                    )
                                                )
                                            }
                                        }
                                    },
                                    onVoiceInput = { app.voiceEngine.startSingleListen { heard -> handlePrompt(heard, fromVoice = true) } }
                                )

                                RoseNav.WORLD -> Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .padding(bottom = if (isWide) 12.dp else 84.dp)
                                ) {
                                    RoseSegmentedBar(
                                        items = WorldSubTab.entries,
                                        selectedItem = worldTab,
                                        labelFor = { it.label },
                                        accentFor = {
                                            when (it) {
                                                WorldSubTab.OFFICE -> RoseColors.JarvisGold
                                                WorldSubTab.GALAXY -> RoseColors.NeuralViolet
                                                WorldSubTab.MARKET -> RoseColors.FridayCyan
                                            }
                                        },
                                        onSelect = { worldTab = it }
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Box(modifier = Modifier.weight(1f)) {
                                        when (worldTab) {
                                            WorldSubTab.OFFICE -> OfficeScreen(
                                                app = app,
                                                activePlan = activePlan,
                                                workspaceFiles = workspaceFiles,
                                                isBusy = isBusy,
                                                isGuestLocked = isGuestLocked,
                                                onCancelTask = { stopActiveTask(announce = true) },
                                                onOpenStudioModels = { currentNav = RoseNav.STUDIO },
                                                onPreviewFile = { openPreviewForPath(it) },
                                                onExportFile = { path ->
                                                    scope.launch {
                                                        val res = withContext(Dispatchers.IO) { app.workspaceStore.exportToDownloads(path) }
                                                        chatEntries.add(
                                                            UiChatEntry(
                                                                id = nextId++,
                                                                fromUser = false,
                                                                agentId = CoreAgentId.ROSE,
                                                                title = "ROSE",
                                                                text = res.fold(
                                                                    onSuccess = { "Exported to $it." },
                                                                    onFailure = { "Export failed: ${it.message}" }
                                                                ),
                                                                badge = if (res.isSuccess) "VERIFIED" else "CHECK"
                                                            )
                                                        )
                                                    }
                                                },
                                                onDispatchDeptTask = { dept ->
                                                    handlePrompt("Share a concise status and top 3 practical ideas for ${dept.name}", forcedCore = dept.primaryCore)
                                                },
                                                onOpenEvolutionLab = { showEvolutionLab = true }
                                            )
                                            WorldSubTab.GALAXY -> GalaxyStructureScreen(
                                                registry = app.registry,
                                                messageBus = app.messageBus,
                                                modelRegistry = app.modelRegistry,
                                                onOpenStudioModels = { currentNav = RoseNav.STUDIO }
                                            )
                                            WorldSubTab.MARKET -> MarketplaceScreen(
                                                marketplace = app.marketplace,
                                                githubClient = app.githubClient,
                                                mcpClient = app.mcpClient,
                                                onPersist = { scope.launch(Dispatchers.IO) { app.persistMarketplace() } },
                                                onPersistSnapshots = { scope.launch(Dispatchers.IO) { app.persistMarketplaceSnapshots() } },
                                                onDeleteEntry = { id -> scope.launch(Dispatchers.IO) { app.db.deleteExtension(id) } },
                                                onRequestBiometric = onRequestBiometric
                                            )
                                        }
                                    }
                                }

                                RoseNav.STUDIO -> SetupAndVisionScreen(
                                    app = app,
                                    activeUser = effectiveUser,
                                    isGuestLocked = isGuestLocked,
                                    onActiveUserChanged = { candidate ->
                                        if (isGuestLocked && candidate.role == AccessLevel.OWNER) {
                                            onRequestBiometric("Unlock Owner profile") { ok, msg ->
                                                scope.launch(Dispatchers.IO) {
                                                    app.db.logSecurityEvent(
                                                        if (ok) "OWNER_UNLOCK" else "UNLOCK_FAILED",
                                                        "Studio profile switch ($msg)"
                                                    )
                                                }
                                                if (ok) {
                                                    app.unlockOwnerSession()
                                                    activeUser = candidate
                                                }
                                            }
                                        } else if (!isGuestLocked) {
                                            activeUser = candidate
                                        }
                                    },
                                    onRequestUnlockOwner = {
                                        onRequestBiometric("Unlock Owner session") { ok, msg ->
                                            scope.launch(Dispatchers.IO) {
                                                app.db.logSecurityEvent(
                                                    if (ok) "OWNER_UNLOCK" else "UNLOCK_FAILED",
                                                    "Studio unlock ($msg)"
                                                )
                                            }
                                            if (ok) app.unlockOwnerSession()
                                        }
                                    },
                                    onOpenLockOverlay = onOpenLockOverlay,
                                    onToggleWakeService = onToggleVoiceService,
                                    onPreviewFile = { openPreviewForPath(it) },
                                    onSummarizeNotifications = { prompt -> handlePrompt(prompt, forcedCore = CoreAgentId.FRIDAY) },
                                    onRunTermuxCommand = { cmd -> handlePrompt("termux: $cmd", forcedCore = CoreAgentId.FRIDAY) },
                                    onOpenEvolutionLab = { showEvolutionLab = true }
                                )
                            }
                        }
                    }
                }
            }

            if (isWide) {
                // Tablet / Foldable / Landscape adaptive Obsidian Navigation Rail
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(84.dp)
                            .padding(vertical = 12.dp, horizontal = 8.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Brush.verticalGradient(listOf(RoseColors.GlassElevated, RoseColors.GlassDock)))
                            .border(0.85.dp, coreAccent.copy(alpha = 0.36f), RoundedCornerShape(24.dp))
                            .padding(vertical = 14.dp, horizontal = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        RoseNav.entries.forEach { nav ->
                            val selected = nav == currentNav
                            val bg by animateColorAsState(
                                if (selected) coreAccent.copy(alpha = 0.24f) else Color.Transparent,
                                tween(if (reducedMotion) 0 else RoseMotion.FastMs),
                                label = "rail-bg"
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bg)
                                    .border(0.75.dp, if (selected) coreAccent.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(16.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentNav = nav
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                Box {
                                    Icon(
                                        nav.icon,
                                        contentDescription = nav.label,
                                        tint = if (selected) coreAccent else RoseColors.TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    if (nav == RoseNav.TALK && isBusy) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(RoseColors.JarvisGold)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    nav.label,
                                    color = if (selected) Color.White else RoseColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    contentArea(Modifier.weight(1f))
                }
            } else {
                // Phone layout with floating frosted command dock
                contentArea(Modifier.fillMaxSize())

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Brush.verticalGradient(listOf(RoseColors.GlassElevated, RoseColors.GlassDock)))
                        .border(0.9.dp, coreAccent.copy(alpha = 0.38f), RoundedCornerShape(28.dp))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoseNav.entries.forEach { nav ->
                        val selected = nav == currentNav
                        val bg by animateColorAsState(
                            if (selected) coreAccent.copy(alpha = 0.24f) else Color.Transparent,
                            tween(if (reducedMotion) 0 else RoseMotion.FastMs),
                            label = "dock-bg"
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(bg)
                                .border(0.75.dp, if (selected) coreAccent.copy(alpha = 0.65f) else Color.Transparent, RoundedCornerShape(20.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentNav = nav
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Box {
                                Icon(
                                    nav.icon,
                                    contentDescription = nav.label,
                                    tint = if (selected) coreAccent else RoseColors.TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                                if (nav == RoseNav.TALK && isBusy) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(RoseColors.JarvisGold)
                                    )
                                }
                            }
                            Text(
                                nav.label,
                                color = if (selected) Color.White else RoseColors.TextMuted,
                                fontSize = 9.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Full-screen Sandboxed Live HTML/CSS/JS Preview Overlay
        previewState?.let { (path, html) ->
            HtmlPreviewOverlay(
                filePath = path,
                htmlContent = html,
                onDismiss = { previewState = null },
                onCopyCode = { code ->
                    app.systemBridge.writeClipboard("ROSE $path", code)
                    previewStatus = "Copied code to clipboard!"
                },
                onExportDownloads = { exportPath ->
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { app.workspaceStore.exportToDownloads(exportPath) }
                        previewStatus = res.fold(
                            onSuccess = { "Exported to $it" },
                            onFailure = { "Export failed: ${it.message}" }
                        )
                    }
                },
                statusNote = previewStatus
            )
        }

        // Full-screen ROSE v10 GENESIS Evolution Lab Overlay
        if (showEvolutionLab) {
            EvolutionLabScreen(
                app = app,
                isGuestLocked = isGuestLocked,
                onClose = { showEvolutionLab = false },
                onRequestBiometric = onRequestBiometric
            )
        }
    }
}
