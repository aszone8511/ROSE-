package com.rose.os.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.theme.LocalReducedMotion
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun VirtualOfficeScreen(
    registry: RoseEcosystemRegistry,
    onDispatchDeptTask: (DepartmentSpec) -> Unit = {}
) {
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val statuses by registry.statusesFlow.collectAsState()
    val events by registry.eventBus.eventsFlow.collectAsState()
    var selectedDept by remember { mutableStateOf<DepartmentSpec?>(null) }
    var demoRunning by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer()

    val pulse = if (reducedMotion) 0.5f else {
        val transition = rememberInfiniteTransition(label = "office-aura")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "comet"
        )
        p
    }

    val activeAgentsCount = registry.subAgents.count {
        val s = statuses[it.id]?.state
        s == AgentRuntimeState.EXECUTING || s == AgentRuntimeState.THINKING
    }
    val errAgentsCount = registry.subAgents.count { statuses[it.id]?.state == AgentRuntimeState.ERROR }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Header + Demo action
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("BLUEPRINT AI OFFICE", color = RoseColors.JarvisGold, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp))
                Text(
                    "Command bridge + 10 glass bays · ${registry.subAgents.size} specialists",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            RoseActionButton(
                label = if (demoRunning) "Live..." else "Demo Flow",
                accent = RoseColors.JarvisGold,
                icon = Icons.Rounded.PlayArrow,
                variant = if (demoRunning) RoseButtonVariant.PRIMARY else RoseButtonVariant.TONAL,
                enabled = !demoRunning,
                compact = true,
                onClick = {
                    demoRunning = true
                    scope.launch {
                        registry.updateAgentState(CoreAgentId.JARVIS.nodeId, AgentRuntimeState.THINKING, "DEMO: Planning mission")
                        val pick = listOf("engineering", "research", "design", "automation")
                        pick.forEach { deptId ->
                            registry.subAgentsForDepartment(deptId).take(3).forEach { agent ->
                                registry.updateAgentState(agent.id, AgentRuntimeState.EXECUTING, "DEMO: Simulating workflow", 0.6f, CoreAgentId.JARVIS.nodeId)
                            }
                            delay(420)
                        }
                        registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.THINKING, "DEMO: Auditing outputs", 0.8f, "engineering-1")
                        delay(680)
                        registry.resetAllToIdle()
                        demoRunning = false
                    }
                }
            )
        }

        // Live KPI Strip
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoseKpiTile("$activeAgentsCount", "Active", RoseColors.FridayCyan, Modifier.weight(1f))
            RoseKpiTile("${registry.subAgents.size - activeAgentsCount - errAgentsCount}", "Standby", RoseColors.TextMuted, Modifier.weight(1f))
            RoseKpiTile("${events.size}", "Events", RoseColors.JarvisGold, Modifier.weight(1f))
            RoseKpiTile("$errAgentsCount", "Alerts", if (errAgentsCount > 0) RoseColors.UltronCrimson else RoseColors.Success, Modifier.weight(1f))
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isSideBySide = maxWidth >= 600.dp

            val blueprintCard: @Composable (Modifier) -> Unit = { mod ->
                GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = mod) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val bridgeH = size.height * 0.14f
                                    if (offset.y < bridgeH) {
                                        selectedDept = null
                                        return@detectTapGestures
                                    }
                                    val cols = 2
                                    val rows = 5
                                    val gridTop = bridgeH + 6f
                                    val cellW = size.width / cols.toFloat()
                                    val cellH = (size.height - gridTop) / rows.toFloat()
                                    val col = (offset.x / cellW).toInt().coerceIn(0, cols - 1)
                                    val row = ((offset.y - gridTop) / cellH).toInt().coerceIn(0, rows - 1)
                                    selectedDept = registry.departments.getOrNull(row * cols + col)
                                }
                            }
                    ) {
                        val gridStep = 30f
                        var gx = 0f
                        while (gx < size.width) {
                            drawLine(Color.White.copy(alpha = 0.028f), Offset(gx, 0f), Offset(gx, size.height), 0.7f)
                            gx += gridStep
                        }
                        var gy = 0f
                        while (gy < size.height) {
                            drawLine(Color.White.copy(alpha = 0.028f), Offset(0f, gy), Offset(size.width, gy), 0.7f)
                            gy += gridStep
                        }

                        // Command Bridge: real coordinates for ROSE, FRIDAY, JARVIS, ULTRON
                        val bridgeH = size.height * 0.135f
                        val nodeCenters = mutableMapOf<String, Offset>()
                        val coreOrder = listOf(CoreAgentId.ROSE, CoreAgentId.FRIDAY, CoreAgentId.JARVIS, CoreAgentId.ULTRON)
                        val hubW = (size.width - 28f) / coreOrder.size
                        coreOrder.forEachIndexed { idx, coreId ->
                            val left = 6f + idx * (hubW + 5f)
                            val top = 4f
                            val h = (bridgeH - 8f).coerceAtLeast(28f)
                            val cColor = RoseColors.accentFor(coreId)
                            val st = statuses[coreId.nodeId]?.state ?: AgentRuntimeState.IDLE
                            val center = Offset(left + hubW / 2f, top + h / 2f)
                            nodeCenters[coreId.nodeId] = center

                            drawRoundRect(
                                color = cColor.copy(alpha = if (st != AgentRuntimeState.IDLE) 0.28f else 0.11f),
                                topLeft = Offset(left, top),
                                size = Size(hubW, h),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                            drawRoundRect(
                                color = cColor.copy(alpha = if (st != AgentRuntimeState.IDLE) 0.95f else 0.48f),
                                topLeft = Offset(left, top),
                                size = Size(hubW, h),
                                cornerRadius = CornerRadius(10f, 10f),
                                style = Stroke(if (st != AgentRuntimeState.IDLE) 2f else 1.1f)
                            )
                            val lbl = textMeasurer.measure(
                                coreId.name,
                                TextStyle(color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            )
                            drawText(lbl, topLeft = Offset(center.x - lbl.size.width / 2f, center.y - lbl.size.height / 2f))
                        }

                        // 10 glass department bays with balanced dot spacing
                        val cols = 2
                        val rows = 5
                        val pad = 6f
                        val gridTop = bridgeH + 6f
                        val cellW = size.width / cols
                        val cellH = (size.height - gridTop) / rows

                        registry.departments.forEachIndexed { idx, dept ->
                            val col = idx % cols
                            val row = idx / cols
                            val left = col * cellW + pad
                            val top = gridTop + row * cellH + pad
                            val w = cellW - pad * 2
                            val h = (cellH - pad * 2).coerceAtLeast(36f)
                            val accent = Color(dept.accentHex)
                            val agents = registry.subAgentsForDepartment(dept.id)
                            nodeCenters[dept.id] = Offset(left + w / 2f, top + h / 2f)

                            val isSelected = selectedDept?.id == dept.id
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    listOf(accent.copy(alpha = if (isSelected) 0.28f else 0.11f), Color(0x66060B15))
                                ),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                            drawRoundRect(
                                color = accent.copy(alpha = if (isSelected) 0.95f else 0.42f),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(12f, 12f),
                                style = Stroke(width = if (isSelected) 2.2f else 1.0f)
                            )

                            val activeInRoom = agents.count {
                                val s = statuses[it.id]?.state
                                s == AgentRuntimeState.EXECUTING || s == AgentRuntimeState.THINKING
                            }
                            val labelLayout = textMeasurer.measure(
                                "${dept.shortName.uppercase()} · ${agents.size}",
                                TextStyle(color = Color.White.copy(alpha = 0.94f), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                            )
                            drawText(labelLayout, topLeft = Offset(left + 10f, top + 6f))

                            if (activeInRoom > 0) {
                                val badgeLayout = textMeasurer.measure(
                                    "● $activeInRoom LIVE",
                                    TextStyle(color = RoseColors.FridayCyan, fontSize = 7.8.sp, fontWeight = FontWeight.Bold)
                                )
                                drawText(badgeLayout, topLeft = Offset(left + w - badgeLayout.size.width - 9f, top + 6f))
                            }

                            val dotCols = 8
                            val dotRows = ((agents.size + dotCols - 1) / dotCols).coerceAtLeast(1)
                            val usableW = (w - 24f).coerceAtLeast(40f)
                            val stepX = usableW / (dotCols - 1).coerceAtLeast(1)
                            val startX = left + 12f
                            val areaTop = top + (h * 0.46f)
                            val areaH = (h * 0.44f).coerceAtLeast(14f)
                            val stepY = if (dotRows > 1) (areaH / (dotRows - 1)).coerceAtMost(16f) else 0f

                            agents.forEachIndexed { aIdx, agent ->
                                val st = statuses[agent.id]?.state ?: AgentRuntimeState.IDLE
                                val cx = startX + (aIdx % dotCols) * stepX
                                val cy = areaTop + (aIdx / dotCols) * stepY
                                val c = if (st == AgentRuntimeState.IDLE) accent.copy(alpha = 0.50f) else RoseColors.stateColor(st)
                                if (st != AgentRuntimeState.IDLE) {
                                    drawCircle(c.copy(alpha = 0.30f), radius = 9.5f, center = Offset(cx, cy))
                                }
                                drawCircle(color = c, radius = if (st == AgentRuntimeState.IDLE) 3.8f else 5.4f, center = Offset(cx, cy))
                            }
                        }

                        // Real routing arcs between Core Bridge hubs and Department bays
                        events.takeLast(12).forEachIndexed { i, ev ->
                            val fromKey = ev.fromNodeId.substringBefore("-")
                            val toKey = ev.toNodeId.substringBefore("-")
                            val start = nodeCenters[fromKey] ?: nodeCenters[CoreAgentId.ROSE.nodeId] ?: Offset(size.width / 2f, bridgeH / 2f)
                            val end = nodeCenters[toKey] ?: nodeCenters[CoreAgentId.ULTRON.nodeId] ?: Offset(size.width / 2f, size.height - 8f)
                            if (start == end) return@forEachIndexed
                            val ctrl = Offset((start.x + end.x) / 2f + if (i % 2 == 0) 28f else -28f, (start.y + end.y) / 2f - 18f)
                            val path = Path().apply {
                                moveTo(start.x, start.y)
                                quadraticTo(ctrl.x, ctrl.y, end.x, end.y)
                            }
                            val ec = RoseColors.stateColor(ev.state)
                            drawPath(path, ec.copy(alpha = 0.30f), style = Stroke(1.6f))
                            val t = (pulse + i * 0.14f) % 1f
                            val inv = 1f - t
                            val px = inv * inv * start.x + 2 * inv * t * ctrl.x + t * t * end.x
                            val py = inv * inv * start.y + 2 * inv * t * ctrl.y + t * t * end.y
                            drawCircle(ec.copy(alpha = 0.36f), radius = 8.5f, center = Offset(px, py))
                            drawCircle(Color.White, radius = 2.8f, center = Offset(px, py))
                        }
                    }
                }
            }

            val inspectorPanel: @Composable (Modifier) -> Unit = { mod ->
                Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selectedDept == null) {
                        Text("RECENT SIGNAL FEED", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                        if (events.isEmpty()) {
                            GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                                RoseEmptyState(
                                    icon = Icons.Rounded.Hub,
                                    title = "Office is quiet",
                                    subtitle = "Tap any glass bay to inspect its specialists, or run Demo Flow to watch live routing across the command bridge.",
                                    accent = RoseColors.JarvisGold
                                )
                            }
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                                items(events.asReversed().take(20), key = { it.id }) { ev ->
                                    val ec = RoseColors.stateColor(ev.state)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(RoseColors.Surface1.copy(alpha = 0.85f))
                                            .border(0.7.dp, ec.copy(alpha = 0.3f), RoundedCornerShape(11.dp))
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Box(Modifier.size(6.dp).clip(CircleShape).background(ec))
                                            Column {
                                                Text(
                                                    "${ev.fromNodeId} → ${ev.toNodeId}",
                                                    color = ec,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                                )
                                                Text(ev.label, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                            }
                                        }
                                        Text(
                                            RoseFormatters.formatRelativeTime(ev.timestampMs),
                                            color = RoseColors.TextDim,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val dept = selectedDept!!
                        val accent = Color(dept.accentHex)
                        val agents = registry.subAgentsForDepartment(dept.id)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${dept.name} (${agents.size})", color = accent, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                Text("Reports to ${dept.primaryCore.name}", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                RoseActionButton(
                                    label = "Send Task",
                                    accent = accent,
                                    icon = Icons.AutoMirrored.Rounded.Send,
                                    compact = true,
                                    onClick = { onDispatchDeptTask(dept) }
                                )
                                RoseActionButton(
                                    label = "",
                                    accent = RoseColors.TextMuted,
                                    icon = Icons.Rounded.Close,
                                    variant = RoseButtonVariant.GHOST,
                                    compact = true,
                                    onClick = { selectedDept = null }
                                )
                            }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                            items(agents, key = { it.id }) { agent ->
                                val st = statuses[agent.id]
                                val stateColor = RoseColors.stateColor(st?.state ?: AgentRuntimeState.IDLE)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(RoseColors.Glass)
                                        .border(0.8.dp, stateColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(agent.name, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                                        Text(agent.role, color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                                        if (!st?.currentTask.isNullOrBlank()) {
                                            Text("› ${st?.currentTask}", color = accent, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    LuminousBadge(st?.state?.name ?: "IDLE", stateColor, pulsing = st?.state == AgentRuntimeState.EXECUTING)
                                }
                            }
                        }
                    }
                }
            }

            if (isSideBySide) {
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    blueprintCard(Modifier.weight(1.25f).fillMaxHeight())
                    inspectorPanel(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    blueprintCard(Modifier.fillMaxWidth().height(372.dp))
                    inspectorPanel(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}
