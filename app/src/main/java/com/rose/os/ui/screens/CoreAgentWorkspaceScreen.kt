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
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.security.UserProfile
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.StreamingTypewriterText
import com.rose.os.ui.components.VoiceWaveformBar
import com.rose.os.ui.theme.RoseColors

data class UiChatEntry(
    val id: Long,
    val fromUser: Boolean,
    val agentId: CoreAgentId,
    val title: String,
    val text: String,
    val badge: String? = null,
    val planSteps: List<String> = emptyList(),
    val animateTyping: Boolean = false
)

@Composable
fun CoreAgentWorkspaceScreen(
    registry: RoseEcosystemRegistry,
    selectedCore: CoreAgentId,
    onSelectCore: (CoreAgentId) -> Unit,
    activeUser: UserProfile,
    chatEntries: List<UiChatEntry>,
    isBusy: Boolean,
    isListening: Boolean,
    rmsLevel: Float,
    speakReplies: Boolean,
    onToggleSpeak: () -> Unit,
    onClearChat: () -> Unit,
    activeProvider: AiProviderConfig?,
    readyProviders: List<AiProviderConfig>,
    onSwitchProvider: (String) -> Unit,
    onOpenAiSetup: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onVoiceInput: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showProviderPicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val profile = registry.coreAgent(selectedCore)
    val accent = RoseColors.accentFor(selectedCore)

    LaunchedEffect(chatEntries.size) {
        if (chatEntries.isNotEmpty()) {
            listState.animateScrollToItem(chatEntries.size - 1)
        }
    }

    val quickChips = when (selectedCore) {
        CoreAgentId.ROSE -> listOf("help", "status", "what do you remember", "what time is it")
        CoreAgentId.FRIDAY -> listOf("Open Settings", "Read screen", "calculate 25 * 48", "read clipboard")
        CoreAgentId.JARVIS -> listOf("Research free AI agent frameworks on GitHub", "Plan a student coding routine")
        CoreAgentId.ULTRON -> listOf("ULTRON, audit all installed integrations", "learned apps")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 76.dp)
    ) {
        // Core Agent identity tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(CoreAgentId.entries) { core ->
                    val isSelected = core == selectedCore
                    val cColor = RoseColors.accentFor(core)
                    Text(
                        text = core.name,
                        color = if (isSelected) Color.White else RoseColors.TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSelected) cColor.copy(alpha = 0.28f) else RoseColors.Glass)
                            .border(0.9.dp, if (isSelected) cColor else RoseColors.GlassBorder, RoundedCornerShape(18.dp))
                            .clickable { onSelectCore(core) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            IconButton(onClick = onToggleSpeak, modifier = Modifier.size(34.dp)) {
                Icon(
                    if (speakReplies) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = "Toggle voice replies",
                    tint = if (speakReplies) accent else RoseColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onClearChat, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear chat", tint = RoseColors.TextMuted, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(8.dp))

        // Stark Reactor Agent Header with LIVE Model Switcher Pill
        GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AnimatedCoreOrb(
                        coreAgent = selectedCore,
                        state = if (isBusy || isListening) AgentRuntimeState.EXECUTING else AgentRuntimeState.IDLE,
                        modifier = Modifier.size(58.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(profile.name, color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text(profile.roleTitle, color = RoseColors.TextPrimary, fontSize = 11.5.sp)
                        Text("${activeUser.displayName} · ${activeUser.role.label}", color = RoseColors.TextMuted, fontSize = 10.sp)
                    }
                    LuminousBadge(
                        text = if (activeProvider != null) "${activeProvider.model.substringAfterLast("/").take(14)} ▾" else "CONNECT AI",
                        color = if (activeProvider != null) RoseColors.Success else RoseColors.Warning,
                        pulsing = isBusy || activeProvider == null,
                        modifier = Modifier.clickable {
                            if (readyProviders.isEmpty()) onOpenAiSetup() else showProviderPicker = !showProviderPicker
                        }
                    )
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

        Spacer(Modifier.height(8.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(quickChips) { prompt ->
                Text(
                    prompt,
                    color = accent,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.11f))
                        .border(0.8.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .clickable { onSendPrompt(prompt) }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Conversation feed with expandable ULTRON trace & streaming reveal
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatEntries, key = { it.id }) { entry ->
                val bubbleAccent = if (entry.fromUser) Color(0xFF64748B) else RoseColors.accentFor(entry.agentId)
                var traceExpanded by remember(entry.id) { mutableStateOf(false) }
                val isAiFailure = !entry.fromUser && (entry.text.contains("No cloud AI provider", true) || entry.text.contains("Could not connect to any", true))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    GlassCard(
                        accent = bubbleAccent,
                        cornerRadius = 15.dp,
                        modifier = Modifier.fillMaxWidth(0.92f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(entry.title, color = bubbleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                if (entry.badge != null) {
                                    LuminousBadge(
                                        text = entry.badge,
                                        color = if (entry.badge.contains("OK")) RoseColors.Success else RoseColors.Warning,
                                        modifier = if (entry.planSteps.isNotEmpty()) Modifier.clickable { traceExpanded = !traceExpanded } else Modifier
                                    )
                                }
                            }
                            StreamingTypewriterText(
                                fullText = entry.text,
                                animate = entry.animateTyping && !entry.fromUser,
                                color = RoseColors.TextPrimary,
                                fontSizeSp = 13f
                            )
                            if (isAiFailure) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "⚡ Open Smart Connect to fix API / Model →",
                                    color = RoseColors.FridayCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { onOpenAiSetup() }
                                )
                            }
                            if (traceExpanded && entry.planSteps.isNotEmpty()) {
                                Column(modifier = Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    entry.planSteps.forEach { step ->
                                        Text("› $step", color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    }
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            IconButton(
                onClick = onVoiceInput,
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
                placeholder = if (isBusy) "Routing through ${selectedCore.name}..." else "Command ${profile.name}...",
                accent = accent,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotBlank()) {
                        onSendPrompt(trimmed)
                        input = ""
                    }
                },
                enabled = !isBusy && input.isNotBlank(),
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (input.isNotBlank()) accent else accent.copy(alpha = 0.28f))
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}
