package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.RoseMarkdownText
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
    val traceMessages: List<com.rose.os.core.agents.AgentMessage> = emptyList(),
    val animateTyping: Boolean = false,
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null,
    val pendingConfirmPrompt: String? = null,
    val usedModelLabel: String? = null,
    val fallbackUsed: Boolean = false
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
    onCopyText: (String) -> Unit = {},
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
    var copiedId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val accent = RoseColors.FridayCyan
    val profile = registry.coreAgent(CoreAgentId.ROSE)

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeTask?.runId) {
        while (activeTask != null) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(copiedId) {
        if (copiedId != null) {
            delay(1500)
            copiedId = null
        }
    }

    LaunchedEffect(chatEntries.size, activeTask?.steps?.size) {
        val target = chatEntries.size + (if (activeTask != null) 1 else 0)
        if (target > 0) listState.animateScrollToItem((target - 1).coerceAtLeast(0))
    }

    val quickChips = listOf(
        "Read screen",
        "Build a dark sci-fi landing page",
        "Find free AI tools and compare them",
        "List files",
        "Proactive brief"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 84.dp)
    ) {
        // Unified Single-Personality ROSE Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    "ROSE",
                    color = accent,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                )
                LuminousBadge(
                    text = if (isBusy) "ACTIVE" else "READY",
                    color = if (isBusy) RoseColors.NeuralViolet else RoseColors.Success,
                    pulsing = isBusy
                )
            }
            Box {
                IconButton(onClick = { showFilesSheet = true }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = "Workspace files (${workspaceFiles.size})",
                        tint = if (workspaceFiles.isNotEmpty()) RoseColors.FridayCyan else RoseColors.TextMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
                if (workspaceFiles.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 5.dp, end = 4.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(RoseColors.FridayCyan)
                    )
                }
            }
            IconButton(onClick = onToggleSpeak, modifier = Modifier.size(34.dp)) {
                Icon(
                    if (speakReplies) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = "Toggle voice replies",
                    tint = if (speakReplies) accent else RoseColors.TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onClearChat, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear chat", tint = RoseColors.TextMuted, modifier = Modifier.size(19.dp))
            }
        }

        Spacer(Modifier.height(6.dp))

        // Unified ROSE Core Status Card
        GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedCoreOrb(
                        coreAgent = CoreAgentId.ROSE,
                        state = if (isBusy || isListening) AgentRuntimeState.EXECUTING else AgentRuntimeState.IDLE,
                        modifier = Modifier.size(48.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (wakeServiceRunning) wakeStatusText else "Personal AI Operating Environment",
                            color = if (wakeServiceRunning) RoseColors.Success else RoseColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${activeUser.displayName} · ${activeUser.role.label} · Specialist routing internal",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                            RoseChip(
                                label = "${prov.displayName.substringBefore(" ")} · ${prov.model.substringAfterLast("/")}",
                                selected = prov.id == activeProvider?.id,
                                accent = RoseColors.Success,
                                onClick = {
                                    onSwitchProvider(prov.id)
                                    showProviderPicker = false
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick Action Chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(quickChips) { prompt ->
                RoseChip(
                    label = prompt,
                    selected = false,
                    accent = accent,
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = { onSendPrompt(prompt) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Conversation feed + Empty Starter + Mission Control Live Card
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (chatEntries.isEmpty() && activeTask == null) {
                item(key = "empty-chat-hero") {
                    GlassCard(accent = accent, cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
                        RoseEmptyState(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "${profile.name} is standing by",
                            subtitle = "Ask anything, request a multi-step research & document task, build an interactive HTML page, or inspect your screen.",
                            accent = accent,
                            actionLabel = quickChips.first(),
                            onAction = { onSendPrompt(quickChips.first()) }
                        )
                    }
                }
            }

            items(chatEntries, key = { it.id }) { entry ->
                val bubbleAccent = if (entry.fromUser) {
                    if (entry.badge == "STEER") RoseColors.JarvisGold else Color(0xFF64748B)
                } else RoseColors.FridayCyan
                var traceExpanded by remember(entry.id) { mutableStateOf(false) }
                val hasTrace = entry.planSteps.isNotEmpty() || entry.traceMessages.isNotEmpty()
                val isAiFailure = !entry.fromUser && (
                    entry.text.contains("No cloud AI provider", true) ||
                        entry.text.contains("Could not connect to any", true)
                    )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    GlassCard(
                        accent = bubbleAccent,
                        cornerRadius = 16.dp,
                        modifier = Modifier.fillMaxWidth(0.94f)
                    ) {
                        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    entry.title,
                                    color = bubbleAccent,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (entry.badge != null) {
                                        LuminousBadge(
                                            text = entry.badge,
                                            color = when {
                                                entry.badge.contains("OK") || entry.badge == "VERIFIED" || entry.badge == "EXIT 0" -> RoseColors.Success
                                                entry.badge == "STEER" || entry.badge == "FALLBACK" -> RoseColors.JarvisGold
                                                entry.badge == "LOCKED" || entry.badge == "BLOCKED" -> RoseColors.UltronCrimson
                                                else -> RoseColors.Warning
                                            },
                                            modifier = if (hasTrace) Modifier.clickable { traceExpanded = !traceExpanded } else Modifier
                                        )
                                    }
                                    Icon(
                                        imageVector = if (copiedId == entry.id) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy message",
                                        tint = if (copiedId == entry.id) RoseColors.Success else RoseColors.TextDim,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onCopyText(entry.text)
                                                copiedId = entry.id
                                            }
                                    )
                                }
                            }

                            RoseMarkdownText(
                                fullText = entry.text,
                                animate = entry.animateTyping && !entry.fromUser,
                                accent = bubbleAccent,
                                textColor = RoseColors.TextPrimary,
                                onCopyCode = { code ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCopyText(code)
                                    copiedId = entry.id
                                }
                            )

                            // Saved Workspace File Actions
                            if (entry.savedFiles.isNotEmpty() || !entry.previewHtmlPath.isNullOrBlank()) {
                                val htmlTarget = entry.previewHtmlPath
                                    ?: entry.savedFiles.firstOrNull { it.endsWith(".html", true) || it.endsWith(".htm", true) }
                                GlassCard(accent = RoseColors.FridayCyan, cornerRadius = 13.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            "WORKSPACE FILES (${entry.savedFiles.size.coerceAtLeast(1)})",
                                            color = RoseColors.FridayCyan,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                        entry.savedFiles.forEach { path ->
                                            Text("• $path", color = RoseColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        if (!htmlTarget.isNullOrBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                RoseActionButton(
                                                    label = "Live Preview",
                                                    accent = RoseColors.FridayCyan,
                                                    icon = Icons.Rounded.Visibility,
                                                    variant = RoseButtonVariant.PRIMARY,
                                                    compact = true,
                                                    onClick = { onPreviewFile(htmlTarget) }
                                                )
                                                RoseActionButton(
                                                    label = "Downloads",
                                                    accent = RoseColors.Success,
                                                    icon = Icons.Rounded.Download,
                                                    compact = true,
                                                    onClick = { onExportFile(htmlTarget) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (!entry.pendingConfirmPrompt.isNullOrBlank()) {
                                val confirmPrompt = entry.pendingConfirmPrompt
                                RoseActionButton(
                                    label = "Authenticate & Run",
                                    accent = RoseColors.UltronCrimson,
                                    icon = Icons.Rounded.Fingerprint,
                                    variant = RoseButtonVariant.DANGER,
                                    onClick = { onConfirmSensitivePrompt(confirmPrompt) }
                                )
                            }

                            if (isAiFailure) {
                                RoseActionButton(
                                    label = "Open Smart Connect",
                                    accent = RoseColors.FridayCyan,
                                    icon = Icons.Rounded.Bolt,
                                    variant = RoseButtonVariant.OUTLINE,
                                    compact = true,
                                    onClick = onOpenAiSetup
                                )
                            }

                            if (!entry.fromUser && hasTrace) {
                                Text(
                                    text = buildString {
                                        append(if (traceExpanded) "▾ " else "▸ ")
                                        append("Behind the scenes (${entry.planSteps.size + entry.traceMessages.size} events)")
                                        if (!entry.usedModelLabel.isNullOrBlank()) append(" · ${entry.usedModelLabel.substringAfterLast('/')}")
                                        if (entry.fallbackUsed) append(" · fallback")
                                    },
                                    color = RoseColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clickable { traceExpanded = !traceExpanded }
                                )
                            }

                            AnimatedVisibility(visible = traceExpanded && hasTrace) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(RoseColors.Void.copy(alpha = 0.72f))
                                        .border(0.75.dp, RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                                        .padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text("INTERNAL ORCHESTRATION TRACE", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                                    entry.planSteps.forEach { step ->
                                        Text("› $step", color = RoseColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    }
                                    entry.traceMessages.forEach { m ->
                                        Text("  [${m.sender}→${m.recipient}] ${m.summary.take(100)}", color = RoseColors.FridayCyan.copy(alpha = 0.85f), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Mission Control Live Task Timeline
            if (activeTask != null) {
                item(key = "live-progress-${activeTask.runId}") {
                    val elapsedLabel = RoseFormatters.formatElapsedSeconds(nowMs - activeTask.startedAtMs)
                    val doneSteps = activeTask.steps.count { it.status == TaskStepStatus.DONE }
                    val taskAccent = RoseColors.accentFor(activeTask.activeCore)
                    GlassCard(accent = taskAccent, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "MISSION CONTROL · ${activeTask.activeCore.name} → ${activeTask.departmentName.uppercase()}",
                                        color = taskAccent,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${activeTask.phase} · $elapsedLabel · $doneSteps/${activeTask.steps.size} steps" +
                                            (if (activeTask.steeringCount > 0) " · ${activeTask.steeringCount} steer" else ""),
                                        color = RoseColors.TextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                RoseActionButton(
                                    label = "STOP",
                                    accent = RoseColors.UltronCrimson,
                                    icon = Icons.Rounded.Stop,
                                    variant = RoseButtonVariant.DANGER,
                                    compact = true,
                                    onClick = onStopActiveTask
                                )
                            }

                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)),
                                color = taskAccent,
                                trackColor = RoseColors.Surface3
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                activeTask.steps.takeLast(6).forEach { st ->
                                    val col = when (st.status) {
                                        TaskStepStatus.RUNNING -> RoseColors.FridayCyan
                                        TaskStepStatus.DONE -> RoseColors.Success
                                        TaskStepStatus.FAILED -> RoseColors.Warning
                                        TaskStepStatus.STEER -> RoseColors.JarvisGold
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                        when (st.status) {
                                            TaskStepStatus.DONE -> Icon(Icons.Rounded.CheckCircle, null, tint = col, modifier = Modifier.size(14.dp).padding(top = 1.dp))
                                            TaskStepStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, null, tint = col, modifier = Modifier.size(14.dp).padding(top = 1.dp))
                                            TaskStepStatus.STEER -> Icon(Icons.Rounded.SwapHoriz, null, tint = col, modifier = Modifier.size(14.dp).padding(top = 1.dp))
                                            TaskStepStatus.RUNNING -> Box(
                                                modifier = Modifier
                                                    .padding(top = 4.dp, start = 2.dp, end = 2.dp)
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(col)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(st.label, color = col, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                                            if (st.detail.isNotBlank()) {
                                                Text(
                                                    st.detail,
                                                    color = RoseColors.TextMuted,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("Keep it simple", "Make it darker", "Summarize progress")) { steer ->
                                    RoseChip(label = steer, selected = false, accent = RoseColors.JarvisGold, onClick = { onSendPrompt(steer) })
                                }
                            }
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

        // Always-enabled command & live-steering composer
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
                    .clip(RoundedCornerShape(15.dp))
                    .background(accent.copy(alpha = if (isListening) 0.42f else 0.18f))
                    .border(0.9.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(15.dp))
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Speak", tint = accent)
            }
            RoseHudInput(
                value = input,
                onValueChange = { input = it },
                placeholder = if (isBusy) "Steer ${activeTask?.activeCore?.name ?: selectedCore.name} live (or type stop)..." else "Command ${profile.name}...",
                accent = if (isBusy) RoseColors.JarvisGold else accent,
                showClear = true,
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
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        when {
                            isBusy && input.isNotBlank() -> RoseColors.JarvisGold
                            input.isNotBlank() -> accent
                            else -> accent.copy(alpha = 0.22f)
                        }
                    )
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = if (isBusy && input.isNotBlank()) Color(0xFF1A1000) else Color.White)
            }
        }
    }

    if (showFilesSheet) {
        Dialog(onDismissRequest = { showFilesSheet = false }) {
            GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("WORKSPACE FILES (${workspaceFiles.size})", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelMedium)
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close files",
                            tint = RoseColors.TextMuted,
                            modifier = Modifier.size(18.dp).clickable { showFilesSheet = false }
                        )
                    }
                    if (workspaceFiles.isEmpty()) {
                        RoseEmptyState(
                            icon = Icons.Rounded.FolderOpen,
                            title = "No saved files yet",
                            subtitle = "Ask JARVIS to build a landing page or HTML tool — ROSE auto-saves it here for live preview.",
                            accent = RoseColors.FridayCyan
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(290.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(workspaceFiles, key = { it.relativePath }) { file ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(RoseColors.Void.copy(alpha = 0.78f))
                                        .border(0.8.dp, RoseColors.GlassBorder, RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            file.relativePath,
                                            color = RoseColors.TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                                        )
                                        Text(
                                            RoseFormatters.formatBytes(file.sizeBytes),
                                            color = RoseColors.TextMuted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (file.isHtml) {
                                            RoseActionButton("Preview", RoseColors.FridayCyan, icon = Icons.Rounded.Visibility, compact = true, onClick = {
                                                showFilesSheet = false
                                                onPreviewFile(file.relativePath)
                                            })
                                        }
                                        RoseActionButton("Export", RoseColors.Success, icon = Icons.Rounded.Download, compact = true, onClick = {
                                            showFilesSheet = false
                                            onExportFile(file.relativePath)
                                        })
                                        RoseActionButton("Delete", RoseColors.UltronCrimson, icon = Icons.Rounded.DeleteOutline, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                                            onDeleteFile(file.relativePath)
                                        })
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
