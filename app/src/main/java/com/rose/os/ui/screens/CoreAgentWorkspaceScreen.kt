package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.orchestrator.TaskRunState
import com.rose.os.core.orchestrator.TaskStepStatus
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.StreamingTypewriterText
import com.rose.os.ui.components.VoiceWaveformBar
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.delay

data class UiChatEntry(
    val id: Long,
    val fromUser: Boolean,
    val agentId: CoreAgentId,
    val title: String,
    val text: String,
    val badge: String? = null,
    val planSteps: List<String> = emptyList(),
    val animateTyping: Boolean = false,
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null,
    val pendingConfirmPrompt: String? = null
)

@Composable
fun CoreAgentWorkspaceScreen(
    registry: RoseEcosystemRegistry,
    selectedCore: CoreAgentId,
    onSelectCore: (CoreAgentId) -> Unit,
    activeUser: UserProfile,
    chatEntries: List<UiChatEntry>,
    activeTask: TaskRunState?,
    isBusy: Boolean,
    isListening: Boolean,
    wakeServiceRunning: Boolean,
    wakeStatusText: String,
    rmsLevel: Float,
    speakReplies: Boolean,
    onToggleSpeak: () -> Unit,
    onToggleWakeService: () -> Unit,
    onClearChat: () -> Unit,
    activeProvider: AiProviderConfig?,
    readyProviders: List<AiProviderConfig>,
    onSwitchProvider: (String) -> Unit,
    onOpenAiSetup: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onStopActiveTask: () -> Unit,
    onPreviewFile: (String) -> Unit,
    onExportFile: (String) -> Unit,
    onDeleteFile: (String) -> Unit = {},
    workspaceFiles: List<WorkspaceFileInfo> = emptyList(),
    onConfirmSensitivePrompt: (String) -> Unit = {},
    onVoiceInput: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showProviderPicker by remember { mutableStateOf(false) }
    var showFilesSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val profile = registry.coreAgent(selectedCore)
    val accent = RoseColors.accentFor(selectedCore)

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeTask?.runId) {
        while (activeTask != null) {
            nowMs = System.currentTimeMillis()
            delay(300)
        }
    }

    LaunchedEffect(chatEntries.size, activeTask?.steps?.size) {
        val target = chatEntries.size + (if (activeTask != null) 1 else 0)
        if (target > 0) listState.animateScrollToItem((target - 1).coerceAtLeast(0))
    }

    val quickChips = when (selectedCore) {
        CoreAgentId.ROSE -> listOf("help", "list files", "show preview", "proactive brief")
        CoreAgentId.FRIDAY -> listOf("Open Settings", "Read screen", "calculate 25 * 48", "read clipboard")
        CoreAgentId.JARVIS -> listOf("Build a dark sci-fi landing page", "Find github android ai agent")
        CoreAgentId.ULTRON -> listOf("ULTRON, audit all installed integrations", "learned apps")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 76.dp)
    ) {
        // Core Agent identity tabs + Wake toggle + voice reply toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CoreAgentId.entries) { core ->
                    val isSelected = core == selectedCore
                    val cColor = RoseColors.accentFor(core)
                    Text(
                        text = core.name,
                        color = if (isSelected) Color.White else RoseColors.TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSelected) cColor.copy(alpha = 0.28f) else RoseColors.Glass)
                            .border(0.9.dp, if (isSelected) cColor else RoseColors.GlassBorder, RoundedCornerShape(18.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectCore(core)
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
            IconButton(onClick = { showFilesSheet = true }, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.FolderOpen,
                    contentDescription = "Workspace files (${workspaceFiles.size})",
                    tint = if (workspaceFiles.isNotEmpty()) RoseColors.FridayCyan else RoseColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onToggleSpeak, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (speakReplies) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = "Toggle voice replies",
                    tint = if (speakReplies) accent else RoseColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onClearChat, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear chat", tint = RoseColors.TextMuted, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(7.dp))

        // Reactor Agent Header with LIVE Model Switcher Pill & Hands-Free Wake Pill
        GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedCoreOrb(
                        coreAgent = selectedCore,
                        state = if (isBusy || isListening) AgentRuntimeState.EXECUTING else AgentRuntimeState.IDLE,
                        modifier = Modifier.size(54.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(profile.name, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text(
                            if (wakeServiceRunning) wakeStatusText else profile.roleTitle,
                            color = if (wakeServiceRunning) RoseColors.Success else RoseColors.TextPrimary,
                            fontSize = 10.5.sp,
                            maxLines = 1
                        )
                        Text("${activeUser.displayName} · ${activeUser.role.label}", color = RoseColors.TextMuted, fontSize = 9.5.sp)
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LuminousBadge(
                            text = if (activeProvider != null) "${activeProvider.model.substringAfterLast("/").take(12)} ▾" else "CONNECT AI",
                            color = if (activeProvider != null) RoseColors.Success else RoseColors.Warning,
                            pulsing = isBusy || activeProvider == null,
                            modifier = Modifier.clickable {
                                if (readyProviders.isEmpty()) onOpenAiSetup() else showProviderPicker = !showProviderPicker
                            }
                        )
                        LuminousBadge(
                            text = if (wakeServiceRunning) "WAKE ON" else "WAKE OFF",
                            color = if (wakeServiceRunning) RoseColors.FridayCyan else RoseColors.TextMuted,
                            pulsing = wakeServiceRunning,
                            modifier = Modifier.clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleWakeService()
                            }
                        )
                    }
                }

                AnimatedVisibility(visible = showProviderPicker && readyProviders.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(readyProviders, key = { it.id }) { prov ->
                            val isActive = prov.id == activeProvider?.id
                            Text(
                                "${prov.displayName.substringBefore(" ")} · ${prov.model.substringAfterLast("/")}",
                                color = if (isActive) Color.White else RoseColors.TextMuted,
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isActive) RoseColors.Success.copy(alpha = 0.25f) else RoseColors.Void)
                                    .border(0.8.dp, if (isActive) RoseColors.Success else RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        onSwitchProvider(prov.id)
                                        showProviderPicker = false
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(7.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(quickChips) { prompt ->
                Text(
                    prompt,
                    color = accent,
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.11f))
                        .border(0.8.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .clickable { onSendPrompt(prompt) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(Modifier.height(7.dp))

        // Conversation feed + LIVE Progress Card during execution!
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatEntries, key = { it.id }) { entry ->
                val bubbleAccent = if (entry.fromUser) {
                    if (entry.badge == "STEER") RoseColors.JarvisGold else Color(0xFF64748B)
                } else RoseColors.accentFor(entry.agentId)
                var traceExpanded by remember(entry.id) { mutableStateOf(false) }
                val isAiFailure = !entry.fromUser && (entry.text.contains("No cloud AI provider", true) || entry.text.contains("Could not connect to any", true))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    GlassCard(
                        accent = bubbleAccent,
                        cornerRadius = 15.dp,
                        modifier = Modifier.fillMaxWidth(0.93f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(entry.title, color = bubbleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                if (entry.badge != null) {
                                    LuminousBadge(
                                        text = entry.badge,
                                        color = when {
                                            entry.badge.contains("OK") -> RoseColors.Success
                                            entry.badge == "STEER" -> RoseColors.JarvisGold
                                            else -> RoseColors.Warning
                                        },
                                        modifier = if (entry.planSteps.isNotEmpty()) Modifier.clickable { traceExpanded = !traceExpanded } else Modifier
                                    )
                                }
                            }
                            StreamingTypewriterText(
                                fullText = entry.text,
                                animate = entry.animateTyping && !entry.fromUser,
                                color = RoseColors.TextPrimary,
                                fontSizeSp = 12.8f
                            )

                            // Real saved file & LIVE PREVIEW action bar!
                            if (entry.savedFiles.isNotEmpty() || !entry.previewHtmlPath.isNullOrBlank()) {
                                val htmlTarget = entry.previewHtmlPath ?: entry.savedFiles.firstOrNull { it.endsWith(".html", true) || it.endsWith(".htm", true) }
                                GlassCard(accent = RoseColors.FridayCyan, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            "WORKSPACE FILES (${entry.savedFiles.size.coerceAtLeast(1)})",
                                            color = RoseColors.FridayCyan,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        entry.savedFiles.forEach { path ->
                                            Text("• $path", color = RoseColors.TextPrimary, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (!htmlTarget.isNullOrBlank()) {
                                                Text(
                                                    "👁 Live Preview",
                                                    color = Color.White,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(RoseColors.FridayCyan.copy(alpha = 0.30f))
                                                        .border(0.9.dp, RoseColors.FridayCyan, RoundedCornerShape(10.dp))
                                                        .clickable { onPreviewFile(htmlTarget) }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                                Text(
                                                    "↓ Downloads",
                                                    color = RoseColors.Success,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(RoseColors.Success.copy(alpha = 0.16f))
                                                        .border(0.8.dp, RoseColors.Success.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                                        .clickable { onExportFile(htmlTarget) }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (!entry.pendingConfirmPrompt.isNullOrBlank()) {
                                val confirmPrompt = entry.pendingConfirmPrompt
                                Text(
                                    "🔐 Authenticate & Run",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(RoseColors.UltronCrimson.copy(alpha = 0.28f))
                                        .border(0.9.dp, RoseColors.UltronCrimson, RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onConfirmSensitivePrompt(confirmPrompt)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }

                            if (isAiFailure) {
                                Text(
                                    "⚡ Open Smart Connect to fix API / Model →",
                                    color = RoseColors.FridayCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { onOpenAiSetup() }
                                )
                            }
                            if (traceExpanded && entry.planSteps.isNotEmpty()) {
                                Column(modifier = Modifier.padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    entry.planSteps.forEach { step ->
                                        Text("› $step", color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live Task Progress Stream Card while running!
            if (activeTask != null) {
                item(key = "live-progress-${activeTask.runId}") {
                    val elapsedSec = ((nowMs - activeTask.startedAtMs) / 1000L).coerceAtLeast(0L)
                    val taskAccent = RoseColors.accentFor(activeTask.activeCore)
                    GlassCard(accent = taskAccent, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "LIVE · ${activeTask.activeCore.name} → ${activeTask.departmentName.uppercase()}",
                                        color = taskAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        letterSpacing = 1.sp
                                    )
                                    Text(
                                        "${activeTask.phase} · ${elapsedSec}s" + (if (activeTask.steeringCount > 0) " · ${activeTask.steeringCount} steer" else ""),
                                        color = RoseColors.TextMuted,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(RoseColors.UltronCrimson.copy(alpha = 0.25f))
                                        .border(0.8.dp, RoseColors.UltronCrimson, RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onStopActiveTask()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = RoseColors.UltronCrimson, modifier = Modifier.size(13.dp))
                                    Text("STOP", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)),
                                color = taskAccent,
                                trackColor = Color.White.copy(alpha = 0.1f)
                            )
                            activeTask.steps.takeLast(6).forEach { st ->
                                val sym = when (st.status) {
                                    TaskStepStatus.RUNNING -> "◌"
                                    TaskStepStatus.DONE -> "✓"
                                    TaskStepStatus.FAILED -> "⚠"
                                    TaskStepStatus.STEER -> "⇄"
                                }
                                val col = when (st.status) {
                                    TaskStepStatus.RUNNING -> RoseColors.FridayCyan
                                    TaskStepStatus.DONE -> RoseColors.Success
                                    TaskStepStatus.FAILED -> RoseColors.Warning
                                    TaskStepStatus.STEER -> RoseColors.JarvisGold
                                }
                                Text(
                                    "$sym ${st.label}" + (if (st.detail.isNotBlank()) " — ${st.detail}" else ""),
                                    color = col,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2
                                )
                            }
                            Text(
                                "You can keep typing or speaking to steer ${activeTask.activeCore.name} live while it works!",
                                color = RoseColors.TextMuted,
                                fontSize = 9.5.sp
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = isListening) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
                VoiceWaveformBar(rmsLevel = rmsLevel, accent = accent)
            }
        }

        Spacer(Modifier.height(6.dp))

        // Input NEVER locks while busy — allows live mid-task steering or "stop"!
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onVoiceInput()
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = if (isListening) 0.45f else 0.2f))
                    .border(0.9.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Speak", tint = accent)
            }
            RoseHudInput(
                value = input,
                onValueChange = { input = it },
                placeholder = if (isBusy) "Steer ${activeTask?.activeCore?.name ?: selectedCore.name} live (or type stop)..." else "Command ${profile.name}...",
                accent = if (isBusy) RoseColors.JarvisGold else accent,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotBlank()) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSendPrompt(trimmed)
                        input = ""
                    }
                },
                enabled = input.isNotBlank(),
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isBusy && input.isNotBlank()) RoseColors.JarvisGold else if (input.isNotBlank()) accent else accent.copy(alpha = 0.28f))
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }

    if (showFilesSheet) {
        Dialog(onDismissRequest = { showFilesSheet = false }) {
            GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("WORKSPACE FILES (${workspaceFiles.size})", color = RoseColors.FridayCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text(
                            "Close",
                            color = RoseColors.TextMuted,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable { showFilesSheet = false }.padding(4.dp)
                        )
                    }
                    if (workspaceFiles.isEmpty()) {
                        Text(
                            "No saved files yet. Ask JARVIS to build a landing page or HTML tool — ROSE auto-saves it here for instant preview.",
                            color = RoseColors.TextMuted,
                            fontSize = 11.sp
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(workspaceFiles, key = { it.relativePath }) { file ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(RoseColors.Void.copy(alpha = 0.72f))
                                        .border(0.8.dp, RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                                        .padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        file.relativePath,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("${file.sizeBytes} bytes", color = RoseColors.TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (file.isHtml) {
                                            Text(
                                                "👁 Preview",
                                                color = Color.White,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(RoseColors.FridayCyan.copy(alpha = 0.28f))
                                                    .clickable {
                                                        showFilesSheet = false
                                                        onPreviewFile(file.relativePath)
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        Text(
                                            "↓ Export",
                                            color = RoseColors.Success,
                                            fontSize = 9.5.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(RoseColors.Success.copy(alpha = 0.16f))
                                                .clickable {
                                                    showFilesSheet = false
                                                    onExportFile(file.relativePath)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                        Text(
                                            "Delete",
                                            color = RoseColors.UltronCrimson,
                                            fontSize = 9.5.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(RoseColors.UltronCrimson.copy(alpha = 0.16f))
                                                .clickable { onDeleteFile(file.relativePath) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
