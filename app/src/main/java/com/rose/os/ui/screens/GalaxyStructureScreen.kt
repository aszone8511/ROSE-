package com.rose.os.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.MessageType
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.theme.RoseColors
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class TopoNode(
    val id: String,
    val label: String,
    val subLabel: String,
    val normX: Float,
    val normY: Float,
    val color: Color,
    val radiusDp: Float,
    val kind: String // "core", "agent", "model"
)

/**
 * Professional real-telemetry intelligence topology replacing the spinning toy galaxy.
 * Default view is a crisp, static layered architecture map showing ONLY genuine
 * directional AgentMessage edges with age decay (<5s solid, 5-60s dashed, >60s History only).
 * An optional "3D Orbit" mode is available OFF by default.
 */
@Composable
fun GalaxyStructureScreen(
    registry: RoseEcosystemRegistry,
    messageBus: AgentMessageBus? = null,
    modelRegistry: ModelRegistry? = null,
    onOpenStudioModels: () -> Unit = {}
) {
    val statuses by registry.statusesFlow.collectAsState()
    val messages = if (messageBus != null) messageBus.messagesFlow.collectAsState().value else emptyList()
    val agentConfigs = if (modelRegistry != null) modelRegistry.agentConfigsFlow.collectAsState().value else emptyMap()
    val accounts = if (modelRegistry != null) modelRegistry.accountsFlow.collectAsState().value else emptyList()
    val routingLogs = if (modelRegistry != null) modelRegistry.routingLogsFlow.collectAsState().value else emptyList()
    val textMeasurer = rememberTextMeasurer()

    var showModelsLayer by remember { mutableStateOf(true) }
    var showHistoryEdges by remember { mutableStateOf(false) }
    var orbitMode by remember { mutableStateOf(false) }
    var orbitYaw by remember { mutableFloatStateOf(0f) }
    var selectedNodeId by remember { mutableStateOf<String?>(null) }

    val now = System.currentTimeMillis()
    val recentEdges = remember(messages, showHistoryEdges, now / 2000L) {
        messages.filter { msg ->
            val age = now - msg.timestampMs
            if (showHistoryEdges) age < 15 * 60_000L else age < 60_000L
        }.takeLast(24)
    }

    val nodes = remember(showModelsLayer, agentConfigs, accounts) {
        buildList {
            add(TopoNode("rose", "ROSE", "Single Voice", 0.50f, 0.14f, RoseColors.FridayCyan, 24f, "core"))
            add(TopoNode("orchestrator", "Orchestrator", "Core Router", 0.50f, 0.34f, RoseColors.NeuralViolet, 18f, "core"))

            // 8 Specialist runners cleanly arranged across 2 balanced rows
            add(TopoNode("planner", "Planner", "DAG", 0.15f, 0.54f, RoseColors.JarvisGold, 15f, "agent"))
            add(TopoNode("researcher", "Research", "Web/GH", 0.38f, 0.54f, RoseColors.FridayCyan, 15f, "agent"))
            add(TopoNode("coder", "Coder", "Build", 0.62f, 0.54f, RoseColors.Success, 15f, "agent"))
            add(TopoNode("automation", "Auto", "Phone", 0.85f, 0.54f, RoseColors.FridayCyan, 15f, "agent"))

            add(TopoNode("vision", "Vision", "Screen", 0.15f, 0.72f, RoseColors.NeuralViolet, 15f, "agent"))
            add(TopoNode("memory_docs", "Memory", "Docs/DB", 0.38f, 0.72f, RoseColors.Success, 15f, "agent"))
            add(TopoNode("security", "Security", "Policy", 0.62f, 0.72f, RoseColors.UltronCrimson, 15f, "agent"))
            add(TopoNode("verifier", "Verifier", "Audit", 0.85f, 0.72f, RoseColors.JarvisGold, 15f, "agent"))

            if (showModelsLayer) {
                val activeAccts = accounts.filter { it.enabled && it.lastHealthStatus != "NO_KEY" }.ifEmpty { accounts.take(3) }
                val shown = activeAccts.take(4)
                shown.forEachIndexed { idx, acct ->
                    val frac = if (shown.size == 1) 0.5f else 0.16f + (0.68f * idx / (shown.size - 1).toFloat())
                    val ok = acct.lastHealthStatus != "NO_KEY"
                    add(
                        TopoNode(
                            id = "acct:${acct.accountId}",
                            label = acct.displayName.substringBefore(" "),
                            subLabel = if (ok) "Ready" else "No Key",
                            normX = frac,
                            normY = 0.90f,
                            color = if (ok) RoseColors.Success else RoseColors.TextDim,
                            radiusDp = 12f,
                            kind = "model"
                        )
                    )
                }
            }
        }
    }

    val labelLayouts = remember(nodes) {
        nodes.associate { n ->
            n.id to textMeasurer.measure(
                n.label,
                TextStyle(
                    color = RoseColors.TextPrimary,
                    fontSize = if (n.kind == "core") 10.5.sp else 9.sp,
                    fontWeight = if (n.kind == "core") FontWeight.Bold else FontWeight.Medium
                )
            )
        }
    }

    val activeTaskCount = messageBus?.activeTasksCount() ?: 0
    val fallbackCount = routingLogs.count { it.isFallback }
    val activeEdgeCount = recentEdges.count { now - it.timestampMs < 60_000L }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "INTELLIGENCE TOPOLOGY",
                    color = RoseColors.NeuralViolet,
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp)
                )
                Text(
                    "Real agent routing & message telemetry · tap any node",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoseKpiTile("$activeTaskCount", "Active Tasks", if (activeTaskCount > 0) RoseColors.FridayCyan else RoseColors.TextMuted, Modifier.weight(1f))
            RoseKpiTile("$activeEdgeCount", "Live Flows", if (activeEdgeCount > 0) RoseColors.NeuralViolet else RoseColors.TextMuted, Modifier.weight(1f))
            RoseKpiTile("$fallbackCount", "Fallbacks", if (fallbackCount > 0) RoseColors.Warning else RoseColors.TextMuted, Modifier.weight(1f))
            RoseKpiTile("${accounts.count { it.lastHealthStatus != "NO_KEY" }}", "Providers", RoseColors.Success, Modifier.weight(1f))
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { RoseChip("Models", showModelsLayer, RoseColors.Success) { showModelsLayer = !showModelsLayer } }
            item { RoseChip("History", showHistoryEdges, RoseColors.JarvisGold) { showHistoryEdges = !showHistoryEdges } }
            item { RoseChip(if (orbitMode) "3D Orbit ON" else "Static Map", orbitMode, RoseColors.NeuralViolet) { orbitMode = !orbitMode } }
        }

        GlassCard(
            accent = RoseColors.NeuralViolet,
            showBrackets = true,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(orbitMode) {
                        if (orbitMode) {
                            detectDragGestures { _, drag ->
                                orbitYaw += drag.x * 0.008f
                            }
                        }
                    }
                    .pointerInput(nodes, orbitMode, orbitYaw) {
                        detectTapGestures { tap ->
                            val hit = nodes.minByOrNull { n ->
                                val p = projectNode(n, size.width.toFloat(), size.height.toFloat(), orbitMode, orbitYaw)
                                hypot(tap.x - p.x, tap.y - p.y)
                            }
                            if (hit != null) {
                                val hp = projectNode(hit, size.width.toFloat(), size.height.toFloat(), orbitMode, orbitYaw)
                                val dist = hypot(tap.x - hp.x, tap.y - hp.y)
                                selectedNodeId = if (dist < 64f) {
                                    if (selectedNodeId == hit.id) null else hit.id
                                } else null
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val posMap = nodes.associate { it.id to projectNode(it, w, h, orbitMode, orbitYaw) }

                // Subtle static structural grid lines (low opacity)
                val gridStroke = Color.White.copy(alpha = 0.04f)
                listOf(0.14f, 0.34f, 0.54f, 0.72f, 0.90f).forEach { ny ->
                    drawLine(gridStroke, Offset(w * 0.06f, h * ny), Offset(w * 0.94f, h * ny), strokeWidth = 1f)
                }

                // Structural edges: ROSE -> Orchestrator -> Specialists -> Bound accounts
                val rosePt = posMap["rose"]
                val orchPt = posMap["orchestrator"]
                if (rosePt != null && orchPt != null) {
                    drawLine(RoseColors.FridayCyan.copy(alpha = 0.35f), rosePt, orchPt, strokeWidth = 2f)
                }
                if (orchPt != null) {
                    nodes.filter { it.kind == "agent" }.forEach { agent ->
                        posMap[agent.id]?.let { ap ->
                            drawLine(Color.White.copy(alpha = 0.11f), orchPt, ap, strokeWidth = 1.2f)
                        }
                    }
                }
                if (showModelsLayer) {
                    nodes.filter { it.kind == "agent" }.forEach { agent ->
                        val boundAcct = agentConfigs[agent.id]?.primaryTarget?.accountId
                        val targetId = if (boundAcct != null) "acct:$boundAcct" else null
                        val src = posMap[agent.id]
                        val dst = targetId?.let { posMap[it] }
                        if (src != null && dst != null) {
                            drawLine(
                                RoseColors.Success.copy(alpha = 0.22f),
                                src,
                                dst,
                                strokeWidth = 1.2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                        }
                    }
                }

                // REAL AgentMessage directional edges with age decay
                val dashed = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                recentEdges.forEach { msg ->
                    val from = posMap[msg.sender] ?: posMap["orchestrator"] ?: return@forEach
                    val to = posMap[msg.recipient] ?: posMap["rose"] ?: return@forEach
                    val age = now - msg.timestampMs
                    val isFresh = age < 5_000L
                    val edgeColor = when (msg.messageType) {
                        MessageType.ERROR_REPORT, MessageType.CHALLENGE -> RoseColors.UltronCrimson
                        MessageType.ESCALATION -> RoseColors.Warning
                        MessageType.COMPLETION -> RoseColors.Success
                        else -> RoseColors.FridayCyan
                    }.copy(alpha = if (isFresh) 0.92f else if (age < 60_000L) 0.48f else 0.22f)

                    val ctrl = Offset((from.x + to.x) * 0.5f, (from.y + to.y) * 0.5f - 28f)
                    val path = Path().apply {
                        moveTo(from.x, from.y)
                        quadraticTo(ctrl.x, ctrl.y, to.x, to.y)
                    }
                    drawPath(
                        path = path,
                        color = edgeColor,
                        style = Stroke(
                            width = if (isFresh) 3.2f else 1.7f,
                            pathEffect = if (isFresh) null else dashed
                        )
                    )
                }

                // Draw nodes & cached labels
                nodes.forEach { node ->
                    val pt = posMap[node.id] ?: return@forEach
                    val r = node.radiusDp * density * 0.65f
                    val isSelected = selectedNodeId == node.id
                    val runtime = statuses[node.id]?.state
                        ?: if (node.id == "rose") statuses[CoreAgentId.ROSE.nodeId]?.state else AgentRuntimeState.IDLE
                    val isActive = runtime == AgentRuntimeState.EXECUTING || runtime == AgentRuntimeState.THINKING

                    if (isActive || isSelected) {
                        drawCircle(node.color.copy(alpha = if (isSelected) 0.28f else 0.16f), radius = r * 1.6f, center = pt)
                    }
                    drawCircle(RoseColors.Void, radius = r, center = pt)
                    drawCircle(
                        color = node.color.copy(alpha = if (isSelected || isActive) 1f else 0.72f),
                        radius = r,
                        center = pt,
                        style = Stroke(width = if (isSelected) 3f else 1.8f)
                    )
                    drawCircle(node.color.copy(alpha = if (isActive) 0.95f else 0.4f), radius = r * 0.34f, center = pt)

                    labelLayouts[node.id]?.let { layout ->
                        drawText(
                            layout,
                            topLeft = Offset(pt.x - layout.size.width / 2f, pt.y + r + 4f)
                        )
                    }
                }
            }
        }

        // Tap-to-inspect real node panel
        val selNode = nodes.firstOrNull { it.id == selectedNodeId }
        if (selNode != null) {
            val nodeCfg = agentConfigs[selNode.id]
            val lastLog = routingLogs.firstOrNull { it.agentId == selNode.id }
            val nodeMsgs = messages.filter { it.sender == selNode.id || it.recipient == selNode.id }.takeLast(3).asReversed()
            GlassCard(accent = selNode.color, cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${selNode.label.uppercase()} · ${selNode.subLabel}",
                            color = selNode.color,
                            style = MaterialTheme.typography.labelMedium
                        )
                        LuminousBadge(
                            if (lastLog?.isFallback == true) "FALLBACK" else selNode.kind.uppercase(),
                            if (lastLog?.isFallback == true) RoseColors.Warning else selNode.color
                        )
                    }
                    if (selNode.kind == "agent") {
                        Text(
                            "Bound model: ${nodeCfg?.primaryTarget?.label ?: "Global default"} · temp=${nodeCfg?.temperature ?: "auto"}",
                            color = RoseColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        if (lastLog != null) {
                            Text(
                                "Last call: ${lastLog.usedTarget} (${lastLog.latencyMs}ms · HTTP ${lastLog.httpCode})",
                                color = RoseColors.TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            RoseActionButton("Edit Model", selNode.color, variant = RoseButtonVariant.TONAL, compact = true, onClick = onOpenStudioModels)
                        }
                    } else if (selNode.kind == "model") {
                        val acctId = selNode.id.removePrefix("acct:")
                        val acct = accounts.firstOrNull { it.accountId == acctId }
                        if (acct != null) {
                            Text(
                                "Status: ${acct.lastHealthStatus} · ${acct.discoveredModels.size} model(s) cached",
                                color = RoseColors.TextSecondary,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    if (nodeMsgs.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(RoseColors.Void.copy(alpha = 0.7f))
                                .border(0.7.dp, RoseColors.GlassBorder, RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            nodeMsgs.forEach { m: AgentMessage ->
                                Text(
                                    "${m.sender}→${m.recipient}: ${m.summary.take(64)} (${RoseFormatters.formatRelativeTime(m.timestampMs)})",
                                    color = RoseColors.TextSecondary,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun projectNode(node: TopoNode, w: Float, h: Float, orbitMode: Boolean, yaw: Float): Offset {
    if (!orbitMode) {
        return Offset(w * node.normX, h * node.normY)
    }
    val cx = w / 2f
    val rx = (node.normX - 0.5f) * w * 0.9f
    val rz = (node.normY - 0.5f) * w * 0.35f
    val rotX = rx * cos(yaw) - rz * sin(yaw)
    val rotZ = rx * sin(yaw) + rz * cos(yaw)
    val scale = 1f + (rotZ / (w * 2f)).coerceIn(-0.22f, 0.22f)
    return Offset(cx + rotX * scale, h * node.normY)
}
