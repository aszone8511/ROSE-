package com.rose.os

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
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
import kotlinx.coroutines.launch

private enum class RoseScreen(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    AGENTS("Agents", Icons.Rounded.AutoAwesome),
    OFFICE("Office", Icons.Rounded.Business),
    GALAXY("Galaxy", Icons.Rounded.Hub),
    MARKET("Market", Icons.Rounded.Extension),
    SETUP("Setup", Icons.Rounded.Settings)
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
                    onOpenLockOverlay = {
                        startActivity(Intent(this, LockScreenActivity::class.java))
                    },
                    onStartVoiceService = {
                        val intent = Intent(this, RoseVoiceService::class.java)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            ContextCompat.startForegroundService(this, intent)
                        } else {
                            startService(intent)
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
    val installedApps = remember { app.appLauncher.loadInstalledApps() }
    val statuses by app.registry.statusesFlow.collectAsState()

    var currentScreen by remember { mutableStateOf(RoseScreen.HOME) }
    var selectedCore by remember { mutableStateOf(CoreAgentId.ROSE) }
    var activeUser by remember {
        mutableStateOf(
            app.db.listUsers().firstOrNull()
                ?: UserProfile("owner-raza", "Raza", AccessLevel.OWNER)
        )
    }
    var isBusy by remember { mutableStateOf(false) }
    var nextId by remember { mutableLongStateOf(2L) }

    val chatEntries = remember {
        mutableStateListOf(
            UiChatEntry(
                id = 1L,
                fromUser = false,
                agentId = CoreAgentId.ROSE,
                title = "ROSE OS ONLINE",
                text = "Welcome back, ${activeUser.displayName}. Say 'Show me the whole structure', 'Open the office', 'Open YouTube', or add a free AI key in Setup to unlock full reasoning.",
                badge = "100 agents ready"
            )
        )
    }

    fun handlePrompt(raw: String) {
        val text = raw.trim()
        if (text.isBlank()) return
        val lower = text.lowercase()

        // Direct spatial UI commands
        if (lower.contains("whole structure") || lower.contains("show galaxy") || lower.contains("show structure")) {
            currentScreen = RoseScreen.GALAXY
            return
        }
        if (lower.contains("open the office") || lower.contains("open office") || lower.contains("virtual office")) {
            currentScreen = RoseScreen.OFFICE
            return
        }

        chatEntries.add(
            UiChatEntry(
                id = nextId++,
                fromUser = true,
                agentId = selectedCore,
                title = activeUser.displayName.uppercase(),
                text = text
            )
        )
        currentScreen = RoseScreen.AGENTS
        isBusy = true
        scope.launch {
            val orchestrator = app.buildOrchestrator()
            val result = orchestrator.handleMessage(text, activeUser)
            selectedCore = result.routedTo
            app.selfImprovement.lessons().firstOrNull()?.let { app.db.saveLesson(it) }
            chatEntries.add(
                UiChatEntry(
                    id = nextId++,
                    fromUser = false,
                    agentId = result.routedTo,
                    title = "${result.routedTo.name} • ${result.department.shortName.uppercase()}",
                    text = result.replyText,
                    badge = if (result.ultronAudit.approved) "ULTRON OK" else "CHECK",
                    planSteps = result.planSteps
                )
            )
            app.voiceEngine.speak(result.replyText.take(200))
            isBusy = false
        }
    }

    val coreAccent = RoseColors.accentFor(
        when (currentScreen) {
            RoseScreen.OFFICE -> CoreAgentId.JARVIS
            RoseScreen.MARKET -> CoreAgentId.FRIDAY
            RoseScreen.GALAXY -> CoreAgentId.ROSE
            else -> selectedCore
        }
    )

    val configuredCount = app.currentProviderConfigs().count {
        it.baseUrl.startsWith("http://127.0.0.1") || it.apiKey.isNotBlank()
    }

    SciFiBackdrop(accent = coreAccent) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            when (currentScreen) {
                RoseScreen.HOME -> HomeLauncherScreen(
                    installedApps = installedApps,
                    activeCore = selectedCore,
                    coreState = statuses[selectedCore.nodeId]?.state ?: AgentRuntimeState.IDLE,
                    batteryPercent = app.systemBridge.batteryPercent(),
                    freeStorageGb = app.systemBridge.freeStorageGb(),
                    activeAgentCount = app.registry.activeCount(),
                    onLaunchApp = { app.appLauncher.launchPackage(it.packageName) },
                    onVoiceTap = {
                        app.voiceEngine.startSingleListen { heard -> handlePrompt(heard) }
                    },
                    onOpenGalaxy = { currentScreen = RoseScreen.GALAXY },
                    onOpenOffice = { currentScreen = RoseScreen.OFFICE },
                    onOpenLockOverlay = onOpenLockOverlay,
                    onOpenAgentChat = { currentScreen = RoseScreen.AGENTS }
                )

                RoseScreen.AGENTS -> CoreAgentWorkspaceScreen(
                    registry = app.registry,
                    selectedCore = selectedCore,
                    onSelectCore = { selectedCore = it },
                    activeUser = activeUser,
                    chatEntries = chatEntries,
                    isBusy = isBusy,
                    configuredProviderSummary = if (configuredCount > 0) "$configuredCount free AI ready" else "No AI key yet",
                    onSendPrompt = { handlePrompt(it) },
                    onVoiceInput = { app.voiceEngine.startSingleListen { heard -> handlePrompt(heard) } }
                )

                RoseScreen.OFFICE -> VirtualOfficeScreen(registry = app.registry)

                RoseScreen.GALAXY -> GalaxyStructureScreen(registry = app.registry)

                RoseScreen.MARKET -> MarketplaceScreen(
                    marketplace = app.marketplace,
                    githubClient = app.githubClient,
                    mcpClient = app.mcpClient
                )

                RoseScreen.SETUP -> SetupAndVisionScreen(
                    app = app,
                    activeUser = activeUser,
                    onActiveUserChanged = { activeUser = it },
                    onOpenLockOverlay = onOpenLockOverlay,
                    onStartVoiceService = onStartVoiceService
                )
            }

            // Minimalist floating bottom command pill
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(RoseColors.Glass)
                    .border(1.dp, coreAccent.copy(alpha = 0.28f), RoundedCornerShape(28.dp))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoseScreen.entries.forEach { screen ->
                    val selected = screen == currentScreen
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (selected) coreAccent.copy(alpha = 0.2f) else Color.Transparent)
                            .clickable { currentScreen = screen }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            screen.icon,
                            contentDescription = screen.label,
                            tint = if (selected) coreAccent else RoseColors.TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            screen.label,
                            color = if (selected) RoseColors.TextPrimary else RoseColors.TextMuted,
                            fontSize = 9.sp
                        )
                    }
                }
            }
        }
    }
}
