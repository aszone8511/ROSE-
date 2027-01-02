package com.rose.os.ui.screens.office

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.RoseApplication
import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.DeliveryStatus
import com.rose.os.core.agents.MessageType
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.voice.RoseVoiceService
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.theme.RoseColors

@Composable
fun OfficeOpsPulseTab(
    app: RoseApplication,
    messages: List<AgentMessage>,
    connectedAccounts: Int,
    fallbackCount: Int,
    docCount: Int,
    activeTaskRunning: Boolean,
    onOpenEvolutionLab: (() -> Unit)? = null
) {
    val accOn by RoseAccessibilityService.isConnected.collectAsState()
    val wakeState by RoseVoiceService.wakeState.collectAsState()
    val overlayOk = app.systemBridge.canDrawOverlays()
    val termuxOk = app.termuxBridge.isTermuxInstalled()

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "pulse-kpis") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoseKpiTile(if (activeTaskRunning) "LIVE" else "IDLE", "Task", if (activeTaskRunning) RoseColors.FridayCyan else RoseColors.TextMuted, Modifier.weight(1f))
                RoseKpiTile("$connectedAccounts", "Providers", if (connectedAccounts > 0) RoseColors.Success else RoseColors.Warning, Modifier.weight(1f))
                RoseKpiTile("$fallbackCount", "Fallbacks", if (fallbackCount > 0) RoseColors.Warning else RoseColors.TextMuted, Modifier.weight(1f))
                RoseKpiTile("$docCount", "Docs", RoseColors.NeuralViolet, Modifier.weight(1f))
            }
        }

        if (onOpenEvolutionLab != null) {
            item(key = "pulse-evolution-lab") {
                GlassCard(
                    accent = RoseColors.NeuralViolet,
                    showBrackets = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenEvolutionLab() }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.Science,
                                contentDescription = null,
                                tint = RoseColors.NeuralViolet,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "GENESIS EVOLUTION LAB",
                                    color = RoseColors.NeuralViolet,
                                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp)
                                )
                                Text(
                                    "Scorecard · Skills · GEPA · PRs · OTA",
                                    color = RoseColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            LuminousBadge("v10", RoseColors.NeuralViolet)
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Open Evolution Lab",
                                tint = RoseColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }


        item(key = "pulse-health") {
            GlassCard(accent = RoseColors.FridayCyan, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SYSTEM READINESS", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HealthChip("Accessibility", accOn, Modifier.weight(1f))
                        HealthChip("Overlay Orb", overlayOk, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HealthChip("Termux", termuxOk, Modifier.weight(1f))
                        GlassCard(accent = RoseColors.NeuralViolet, cornerRadius = 10.dp, modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Voice", color = RoseColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                                Text(wakeState.name.take(9), color = RoseColors.NeuralViolet, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        item(key = "pulse-feed-hdr") {
            Text(
                "INTERNAL MESSAGE STREAM (${messages.size})",
                color = RoseColors.TextMuted,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp)
            )
        }

        if (messages.isEmpty()) {
            item(key = "pulse-empty") {
                GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                    RoseEmptyState(
                        icon = Icons.Rounded.Forum,
                        title = "All specialists standing by",
                        subtitle = "No idle chatter is generated. Give ROSE a multi-step request to see real inter-agent messages here.",
                        accent = RoseColors.FridayCyan
                    )
                }
            }
        } else {
            items(messages.asReversed().take(30), key = { it.messageId }) { msg ->
                val accent = when (msg.messageType) {
                    MessageType.ERROR_REPORT, MessageType.CHALLENGE -> RoseColors.UltronCrimson
                    MessageType.ESCALATION -> RoseColors.Warning
                    MessageType.COMPLETION -> RoseColors.Success
                    MessageType.FINDINGS -> RoseColors.NeuralViolet
                    else -> RoseColors.FridayCyan
                }
                GlassCard(accent = accent, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${msg.sender} → ${msg.recipient}",
                                color = accent,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            LuminousBadge(
                                text = if (msg.status == DeliveryStatus.DELIVERED) msg.messageType.name.replace("_", " ") else msg.status.name,
                                color = accent
                            )
                        }
                        Text(
                            msg.summary,
                            color = RoseColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            RoseFormatters.formatRelativeTime(msg.timestampMs) + " · task ${msg.taskId.takeLast(6)}",
                            color = RoseColors.TextDim,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthChip(label: String, ok: Boolean, modifier: Modifier = Modifier) {
    val accent = if (ok) RoseColors.Success else RoseColors.TextDim
    GlassCard(accent = accent, cornerRadius = 10.dp, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = RoseColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(if (ok) "READY" else "OFF", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
