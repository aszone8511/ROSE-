package com.rose.os.ui.screens.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.orchestrator.NodeStatus
import com.rose.os.core.orchestrator.TaskPlan
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.theme.RoseColors

@Composable
fun OfficeTasksTab(
    activePlan: TaskPlan?,
    messages: List<AgentMessage>,
    isBusy: Boolean,
    onCancelTask: () -> Unit
) {
    if (activePlan == null) {
        val recentTaskIds = messages.map { it.taskId }.distinct().takeLast(6).asReversed()
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "tasks-empty") {
                GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                    RoseEmptyState(
                        icon = Icons.Rounded.AccountTree,
                        title = "No active multi-step plan",
                        subtitle = "Ask ROSE something with multiple steps (e.g. \"Find free AI tools, compare them, save a report in docs/ai.md\") to inspect the live DAG here.",
                        accent = RoseColors.JarvisGold
                    )
                }
            }
            if (recentTaskIds.isNotEmpty()) {
                item(key = "tasks-history-hdr") {
                    Text("RECENT TASK THREADS", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                }
                items(recentTaskIds, key = { it }) { tid ->
                    val threadMsgs = messages.filter { it.taskId == tid }
                    GlassCard(accent = RoseColors.GlassBorder, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tid, color = RoseColors.JarvisGold, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            Text(
                                "${threadMsgs.size} message(s) · last: ${threadMsgs.lastOrNull()?.summary.orEmpty()}",
                                color = RoseColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "plan-header") {
            GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("EXECUTION PLAN · REV ${activePlan.revision}", color = RoseColors.JarvisGold, style = MaterialTheme.typography.labelMedium)
                            Text(activePlan.goal, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (isBusy) {
                            RoseActionButton(
                                label = "Cancel",
                                accent = RoseColors.UltronCrimson,
                                icon = Icons.Rounded.Stop,
                                variant = RoseButtonVariant.DANGER,
                                compact = true,
                                onClick = onCancelTask
                            )
                        }
                    }
                    val verified = activePlan.nodes.count { it.status == NodeStatus.VERIFIED }
                    Text(
                        "$verified / ${activePlan.nodes.size} step(s) verified",
                        color = RoseColors.TextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        items(activePlan.nodes, key = { it.nodeId }) { node ->
            val accent = when (node.status) {
                NodeStatus.VERIFIED -> RoseColors.Success
                NodeStatus.RUNNING -> RoseColors.FridayCyan
                NodeStatus.FAILED, NodeStatus.AWAITING_AUTH -> RoseColors.UltronCrimson
                NodeStatus.SKIPPED, NodeStatus.CANCELLED -> RoseColors.Warning
                NodeStatus.PENDING -> RoseColors.TextDim
            }
            GlassCard(accent = accent, cornerRadius = 13.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${node.nodeId} · ${node.title}",
                            color = RoseColors.TextPrimary,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        LuminousBadge(node.status.name.replace("_", " "), accent, pulsing = node.status == NodeStatus.RUNNING)
                    }
                    Text(
                        buildString {
                            append("Agent: ${node.assignedAgent}")
                            if (!node.toolName.isNullOrBlank()) append(" · Tool: ${node.toolName}")
                            if (node.dependsOn.isNotEmpty()) append(" · Needs: ${node.dependsOn.joinToString()}")
                            if (node.attempts > 0) append(" · Try ${node.attempts}")
                        },
                        color = RoseColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (!node.error.isNullOrBlank()) {
                        Text("Error: ${node.error}", color = RoseColors.UltronCrimson, style = MaterialTheme.typography.bodySmall)
                    } else if (node.resultSummary.isNotBlank()) {
                        Text(node.resultSummary, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
