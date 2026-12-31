package com.rose.os.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.security.UserProfile
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors

data class UiChatEntry(
    val id: Long,
    val fromUser: Boolean,
    val agentId: CoreAgentId,
    val title: String,
    val text: String,
    val badge: String? = null,
    val planSteps: List<String> = emptyList()
)

@Composable
fun CoreAgentWorkspaceScreen(
    registry: RoseEcosystemRegistry,
    selectedCore: CoreAgentId,
    onSelectCore: (CoreAgentId) -> Unit,
    activeUser: UserProfile,
    chatEntries: List<UiChatEntry>,
    isBusy: Boolean,
    configuredProviderSummary: String,
    onSendPrompt: (String) -> Unit,
    onVoiceInput: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val profile = registry.coreAgent(selectedCore)
    val accent = RoseColors.accentFor(selectedCore)
    val quickChips = when (selectedCore) {
        CoreAgentId.ROSE -> listOf("Show my status", "Read screen", "Help me plan my day")
        CoreAgentId.FRIDAY -> listOf("Open YouTube", "Open Settings", "Read screen")
        CoreAgentId.JARVIS -> listOf("Research free AI agent frameworks on GitHub", "Design a study workflow")
        CoreAgentId.ULTRON -> listOf("ULTRON, audit all installed integrations", "Security check external tools")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 74.dp)
    ) {
        // Core Agent selector bar (unique identity per agent!)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CoreAgentId.entries) { core ->
                val isSelected = core == selectedCore
                val cColor = RoseColors.accentFor(core)
                Text(
                    text = core.name,
                    color = if (isSelected) Color.White else RoseColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isSelected) cColor.copy(alpha = 0.28f) else RoseColors.Glass)
                        .border(1.dp, if (isSelected) cColor else RoseColors.GlassBorder, RoundedCornerShape(20.dp))
                        .clickable { onSelectCore(core) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Unique Agent Header Card
        GlassCard(accent = accent, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedCoreOrb(
                    coreAgent = selectedCore,
                    state = if (isBusy) AgentRuntimeState.EXECUTING else AgentRuntimeState.IDLE,
                    modifier = Modifier.size(64.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(profile.name, color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text(profile.roleTitle, color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Speaker: ${activeUser.displayName} (${activeUser.role.label}) • $configuredProviderSummary",
                        color = RoseColors.TextMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick contextual chips tailored to the selected core agent
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(quickChips) { prompt ->
                Text(
                    prompt,
                    color = accent,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .clickable { onSendPrompt(prompt) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Conversation & live execution trace
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatEntries, key = { it.id }) { entry ->
                val bubbleAccent = if (entry.fromUser) Color(0xFF64748B) else RoseColors.accentFor(entry.agentId)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    GlassCard(
                        accent = bubbleAccent,
                        cornerRadius = 16.dp,
                        modifier = Modifier.fillMaxWidth(0.9f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(entry.title, color = bubbleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                if (entry.badge != null) {
                                    Text(entry.badge, color = RoseColors.TextMuted, fontSize = 10.sp)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(entry.text, color = RoseColors.TextPrimary, fontSize = 13.sp, lineHeight = 19.sp)
                            if (entry.planSteps.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                entry.planSteps.forEach { step ->
                                    Text("• $step", color = RoseColors.TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Input bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onVoiceInput,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = 0.2f))
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Speak to ROSE", tint = accent)
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ask ${profile.name} anything...", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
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
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}
