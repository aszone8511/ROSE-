package com.rose.os

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.launcher.InstalledApp
import com.rose.os.platform.lock.LockScreenActivity
import com.rose.os.platform.voice.RoseVoiceService
import com.rose.os.ui.components.SciFiBackdrop
import com.rose.os.ui.screens.CoreAgentWorkspaceScreen
import com.rose.os.ui.screens.GalaxyStructureScreen
import com.rose.os.ui.screens.HomeLauncherScreen
import com.rose.os.ui.screens.MarketplaceScreen
import com.rose.os.ui.screens.SetupAndVisionScreen
import com.rose.os.ui.screens.UiChatEntry
import com.rose.os.ui.screens.VirtualOfficeScreen
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class RoseNav(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    TALK("Talk", Icons.Rounded.AutoAwesome),
    WORLD("World", Icons.Rounded.Hub),
    STUDIO("Studio", Icons.Rounded.Tune)
}

private enum class WorldSubTab(val label: String) {
    OFFICE("2D Office"),
    GALAXY("Neural Galaxy"),
    MARKET("Marketplace")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as RoseApplication

        setContent {
            RoseTheme {
                RoseOsShell(
                    app = app,
                    onOpenLockOverlay = { startActivity(Intent(this, LockScreenActivity::class.java)) },
                    onStartVoiceService = {
                        val intent = Intent(this, RoseVoiceService::class.java)
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                ContextCompat.startForegroundService(this, intent)
                            } else {
                                startService(intent)
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun RoseOsShell(
    app: RoseApplication,
    onOpenLockOverlay: () -> Unit,
    onStartVoiceService: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val statuses by app.registry.statusesFlow.collectAsState()
    val providers by app.cachedProviders.collectAsState()
    val preferredId by app.preferredProviderId.collectAsState()
    val isListening by app.voiceEngine.isListening.collectAsState()
    val rmsLevel by app.voiceEngine.rmsLevel.collectAsState()
    val voiceError by app.voiceEngine.voiceError.collectAsState()

    var currentNav by remember { mutableStateOf(RoseNav.HOME) }
    var worldTab by remember { mutableStateOf(WorldSubTab.OFFICE) }
    var selectedCore by remember { mutableStateOf(CoreAgentId.ROSE) }
    var speakReplies by remember { mutableStateOf(app.vault.getString("speak_replies", "false") == "true") }

    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var freeStorageGb by remember { mutableDoubleStateOf(0.0) }

    var activeUser by remember {
        mutableStateOf(
            runCatching { app.db.listUsers().firstOrNull() }.getOrNull()
                ?: UserProfile("owner-raza", "Raza", AccessLevel.OWNER)
        )
    }
    var isBusy by remember { mutableStateOf(false) }
    var nextId by remember { mutableLongStateOf(2L) }
    val chatEntries = remember { mutableStateListOf<UiChatEntry>() }

    LaunchedEffect(Unit) {
        val loadedApps = withContext(Dispatchers.IO) { app.appLauncher.loadInstalledApps() }
        val bat = withContext(Dispatchers.IO) { app.systemBridge.batteryPercent() }
        val free = withContext(Dispatchers.IO) { app.systemBridge.freeStorageGb() }
        val savedChat = withContext(Dispatchers.IO) { runCatching { app.db.listChatMessages(40) }.getOrDefault(emptyList()) }

        installedApps = loadedApps
        batteryPercent = bat
        freeStorageGb = free
        if (savedChat.isNotEmpty()) {
            savedChat.forEach { m ->
                chatEntries.add(
                    UiChatEntry(
                        id = m.id,
                        fromUser = m.fromUser,
                        agentId = runCatching { CoreAgentId.valueOf(m.agentName) }.getOrDefault(CoreAgentId.ROSE),
                        title = m.title,
                        text = m.body,
                        badge = m.badge,
                        planSteps = m.planSteps,
                        animateTyping = false
                    )
                )
            }
            nextId = savedChat.maxOf { it.id } + 1L
        } else {
            chatEntries.add(
                UiChatEntry(
                    id = 1L,
                    fromUser = false,
                    agentId = CoreAgentId.ROSE,
                    title = "ROSE OS · AURA v3.0",
                    text = "Welcome back, ${activeUser.displayName}. Tap SETUP AI to auto-connect any free cloud key (OpenRouter, Gemini, Groq, or NVIDIA) in one tap—live models are fetched directly from the provider.",
                    badge = "ONLINE",
                    animateTyping = true
                )
            )
        }
    }

    fun handlePrompt(raw: String, fromVoice: Boolean = false) {
        val text = raw.trim()
        if (text.isBlank()) return
        val lower = text.lowercase()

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

        val userTitle = activeUser.displayName.uppercase()
        chatEntries.add(UiChatEntry(nextId++, true, selectedCore, userTitle, text))
        scope.launch(Dispatchers.IO) { app.db.saveChatMessage(true, selectedCore.name, userTitle, text, null, emptyList()) }

        currentNav = RoseNav.TALK
        isBusy = true
        scope.launch {
            val result = app.orchestrator().handleMessage(text, activeUser)
            selectedCore = result.routedTo
            app.selfImprovement.lessons().firstOrNull()?.let { lesson ->
                withContext(Dispatchers.IO) { app.db.saveLesson(lesson) }
            }
            val title = "${result.routedTo.name} · ${result.department.shortName.uppercase()}"
            val badge = if (result.ultronAudit.approved) "ULTRON OK" else "CHECK"
            chatEntries.add(
                UiChatEntry(
                    id = nextId++,
                    fromUser = false,
                    agentId = result.routedTo,
                    title = title,
                    text = result.replyText,
                    badge = badge,
                    planSteps = result.planSteps,
                    animateTyping = true
                )
            )
            withContext(Dispatchers.IO) {
                app.db.saveChatMessage(false, result.routedTo.name, title, result.replyText, badge, result.planSteps)
            }
            if (speakReplies || fromVoice) app.voiceEngine.speak(result.replyText.take(220))
            isBusy = false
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
    // Smooth 550ms atmospheric color cross-fade across the entire OS!
    val coreAccent by animateColorAsState(targetAccent, tween(550), label = "os-accent")

    val readyProviders = providers.filter { it.apiKey.isNotBlank() }
    val activeProvider = readyProviders.firstOrNull { it.id == preferredId } ?: readyProviders.minByOrNull { it.priority }

    SciFiBackdrop(accent = coreAccent) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Crossfade(targetState = currentNav, animationSpec = tween(260), label = "nav-fade") { nav ->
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
                        rmsLevel = rmsLevel,
                        voiceError = voiceError,
                        onLaunchApp = { app.appLauncher.launchPackage(it.packageName) },
                        onVoiceTap = { app.voiceEngine.startSingleListen { heard -> handlePrompt(heard, fromVoice = true) } },
                        onOpenLockOverlay = onOpenLockOverlay,
                        onOpenAgentChat = { currentNav = RoseNav.TALK },
                        onOpenAiSetup = { currentNav = RoseNav.STUDIO }
                    )

                    RoseNav.TALK -> CoreAgentWorkspaceScreen(
                        registry = app.registry,
                        selectedCore = selectedCore,
                        onSelectCore = { selectedCore = it },
                        activeUser = activeUser,
                        chatEntries = chatEntries,
                        isBusy = isBusy,
                        isListening = isListening,
                        rmsLevel = rmsLevel,
                        speakReplies = speakReplies,
                        onToggleSpeak = {
                            speakReplies = !speakReplies
                            app.vault.putString("speak_replies", speakReplies.toString())
                            if (!speakReplies) app.voiceEngine.stopSpeaking()
                        },
                        onClearChat = {
                            chatEntries.clear()
                            scope.launch(Dispatchers.IO) { app.db.clearChatMessages() }
                        },
                        activeProvider = activeProvider,
                        readyProviders = readyProviders,
                        onSwitchProvider = { app.setPreferredProvider(it) },
                        onOpenAiSetup = { currentNav = RoseNav.STUDIO },
                        onSendPrompt = { handlePrompt(it, fromVoice = false) },
                        onVoiceInput = { app.voiceEngine.startSingleListen { heard -> handlePrompt(heard, fromVoice = true) } }
                    )

                    RoseNav.WORLD -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .padding(bottom = 80.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WorldSubTab.entries.forEach { tab ->
                                val sel = tab == worldTab
                                val tAccent = when (tab) {
                                    WorldSubTab.OFFICE -> RoseColors.JarvisGold
                                    WorldSubTab.GALAXY -> RoseColors.NeuralViolet
                                    WorldSubTab.MARKET -> RoseColors.FridayCyan
                                }
                                Text(
                                    tab.label,
                                    color = if (sel) Color.White else RoseColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (sel) tAccent.copy(alpha = 0.25f) else RoseColors.Glass)
                                        .border(0.9.dp, if (sel) tAccent else RoseColors.GlassBorder, RoundedCornerShape(14.dp))
                                        .clickable { worldTab = tab }
                                        .padding(vertical = 8.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            when (worldTab) {
                                WorldSubTab.OFFICE -> VirtualOfficeScreen(registry = app.registry)
                                WorldSubTab.GALAXY -> GalaxyStructureScreen(registry = app.registry)
                                WorldSubTab.MARKET -> MarketplaceScreen(
                                    marketplace = app.marketplace,
                                    githubClient = app.githubClient,
                                    mcpClient = app.mcpClient,
                                    onPersist = { scope.launch(Dispatchers.IO) { app.persistMarketplace() } }
                                )
                            }
                        }
                    }

                    RoseNav.STUDIO -> SetupAndVisionScreen(
                        app = app,
                        activeUser = activeUser,
                        onActiveUserChanged = { activeUser = it },
                        onOpenLockOverlay = onOpenLockOverlay,
                        onStartVoiceService = onStartVoiceService
                    )
                }
            }

            // Whisper-quiet floating frosted command dock
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xE8070C18))
                    .border(0.9.dp, coreAccent.copy(alpha = 0.36f), RoundedCornerShape(28.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoseNav.entries.forEach { nav ->
                    val selected = nav == currentNav
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (selected) coreAccent.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { currentNav = nav }
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            nav.icon,
                            contentDescription = nav.label,
                            tint = if (selected) coreAccent else RoseColors.TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            nav.label,
                            color = if (selected) Color.White else RoseColors.TextMuted,
                            fontSize = 9.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}
