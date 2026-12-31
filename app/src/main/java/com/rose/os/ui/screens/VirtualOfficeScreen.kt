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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun VirtualOfficeScreen(
    registry: RoseEcosystemRegistry,
    onDispatchDeptTask: (DepartmentSpec) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val statuses by registry.statusesFlow.collectAsState()
    val events by registry.eventBus.eventsFlow.collectAsState()
    var selectedDept by remember { mutableStateOf<DepartmentSpec?>(null) }
    var demoRunning by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer()

    val transition = rememberInfiniteTransition(label = "office-aura")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "comet"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("BLUEPRINT AI OFFICE", color = RoseColors.JarvisGold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Text("10 Glass Bays · 100 Specialists · ${events.size} flow events", color = RoseColors.TextMuted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (demoRunning) "DEMO LIVE" else "Demo Flow",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(RoseColors.JarvisGold.copy(alpha = if (demoRunning) 0.4f else 0.2f))
                        .border(0.8.dp, RoseColors.JarvisGold, RoundedCornerShape(10.dp))
                        .clickable(enabled = !demoRunning) {
                            demoRunning = true
                            scope.launch {
                                registry.updateAgentState(CoreAgentId.JARVIS.nodeId, AgentRuntimeState.THINKING, "DEMO: Planning mission")
                                val pick = listOf("engineering", "research", "design", "automation")
                                pick.forEach { deptId ->
                                    registry.subAgentsForDepartment(deptId).take(3).forEach { agent ->
                                        registry.updateAgentState(agent.id, AgentRuntimeState.EXECUTING, "DEMO: Simulating workflow", 0.6f, CoreAgentId.JARVIS.nodeId)
                                    }
                                    delay(450)
                                }
                                registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.THINKING, "DEMO: Auditing outputs", 0.8f, "engineering-1")
                                delay(700)
                                registry.resetAllToIdle()
                                demoRunning = false
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(Modifier.height(7.dp))

        GlassCard(
            accent = RoseColors.JarvisGold,
            showBrackets = true,
            modifier = Modifier.fillMaxWidth().height(332.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val cols = 2
                            val rows = 5
                            val cellW = size.width / cols.toFloat()
                            val cellH = size.height / rows.toFloat()
                            val col = (offset.x / cellW).toInt().coerceIn(0, cols - 1)
                            val row = (offset.y / cellH).toInt().coerceIn(0, rows - 1)
                            selectedDept = registry.departments.getOrNull(row * cols + col)
                        }
                    }
            ) {
                val gridStep = 28f
                var gx = 0f
                while (gx < size.width) {
                    drawLine(Color.White.copy(alpha = 0.03f), Offset(gx, 0f), Offset(gx, size.height), 0.7f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < size.height) {
                    drawLine(Color.White.copy(alpha = 0.03f), Offset(0f, gy), Offset(size.width, gy), 0.7f)
                    gy += gridStep
                }

                val cols = 2
                val rows = 5
                val pad = 7f
                val cellW = size.width / cols
                val cellH = size.height / rows
                val roomCenters = mutableMapOf<String, Offset>()

                registry.departments.forEachIndexed { idx, dept ->
                    val col = idx % cols
                    val row = idx / cols
                    val left = col * cellW + pad
                    val top = row * cellH + pad
                    val w = cellW - pad * 2
                    val h = cellH - pad * 2
                    val accent = Color(dept.accentHex)
                    val agents = registry.subAgentsForDepartment(dept.id)
                    roomCenters[dept.id] = Offset(left + w / 2f, top + h / 2f)

                    val isSelected = selectedDept?.id == dept.id
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(accent.copy(alpha = if (isSelected) 0.25f else 0.11f), Color(0x66060B15))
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
                        style = Stroke(width = if (isSelected) 2.2f else 1.1f)
                    )

                    val activeInRoom = agents.count {
                        val s = statuses[it.id]?.state
                        s == AgentRuntimeState.EXECUTING || s == AgentRuntimeState.THINKING
                    }
                    val labelLayout = textMeasurer.measure(
                        "${dept.shortName.uppercase()} · ${agents.size}",
                        TextStyle(color = Color.White.copy(alpha = 0.94f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    )
                    drawText(labelLayout, topLeft = Offset(left + 10f, top + 6f))

                    if (activeInRoom > 0) {
                        val badgeLayout = textMeasurer.measure(
                            "● $activeInRoom LIVE",
                            TextStyle(color = RoseColors.FridayCyan, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        )
                        drawText(badgeLayout, topLeft = Offset(left + w - badgeLayout.size.width - 10f, top + 7f))
                    }

                    val dotCols = 8
                    val usableW = (w - 24f).coerceAtLeast(40f)
                    val stepX = usableW / (dotCols - 1).coerceAtLeast(1)
                    val startX = left + 12f
                    val startY = top + (h * 0.56f)
                    agents.forEachIndexed { aIdx, agent ->
                        val st = statuses[agent.id]?.state ?: AgentRuntimeState.IDLE
                        val cx = startX + (aIdx % dotCols) * stepX
                        val cy = startY + (aIdx / dotCols) * 14f
                        val c = if (st == AgentRuntimeState.IDLE) accent.copy(alpha = 0.52f) else RoseColors.stateColor(st)
                        if (st != AgentRuntimeState.IDLE) {
                            drawCircle(c.copy(alpha = 0.28f), radius = 10f, center = Offset(cx, cy))
                        }
                        drawCircle(color = c, radius = if (st == AgentRuntimeState.IDLE) 4f else 5.8f, center = Offset(cx, cy))
                    }
                }

                events.takeLast(10).forEachIndexed { i, ev ->
                    val fromDept = ev.fromNodeId.substringBefore("-")
                    val toDept = ev.toNodeId.substringBefore("-")
                    val start = roomCenters[fromDept] ?: Offset(size.width / 2f, 4f)
                    val end = roomCenters[toDept] ?: Offset(size.width / 2f, size.height - 4f)
                    val ctrl = Offset((start.x + end.x) / 2f + 30f, (start.y + end.y) / 2f - 20f)
                    val path = Path().apply {
                        moveTo(start.x, start.y)
                        quadraticTo(ctrl.x, ctrl.y, end.x, end.y)
                    }
                    val ec = RoseColors.stateColor(ev.state)
                    drawPath(path, ec.copy(alpha = 0.26f), style = Stroke(1.6f))
                    val t = (pulse + i * 0.14f) % 1f
                    val inv = 1f - t
                    val px = inv * inv * start.x + 2 * inv * t * ctrl.x + t * t * end.x
                    val py = inv * inv * start.y + 2 * inv * t * ctrl.y + t * t * end.y
                    drawCircle(ec.copy(alpha = 0.35f), radius = 9f, center = Offset(px, py))
                    drawCircle(Color.White, radius = 3.2f, center = Offset(px, py))
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (selectedDept == null) {
            Text("Tap any room bay above to inspect its live agents & dispatch a task.", color = RoseColors.TextMuted, fontSize = 10.5.sp)
        } else {
            val dept = selectedDept!!
            val accent = Color(dept.accentHex)
            val agents = registry.subAgentsForDepartment(dept.id)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${dept.name} (${agents.size})", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Send Task →",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.28f))
                            .border(0.8.dp, accent, RoundedCornerShape(10.dp))
                            .clickable { onDispatchDeptTask(dept) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                    Text("Clear", color = RoseColors.TextMuted, fontSize = 10.5.sp, modifier = Modifier.clickable { selectedDept = null }.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Spacer(Modifier.height(4.dp))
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(agent.name, color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(agent.role, color = RoseColors.TextMuted, fontSize = 10.sp)
                            if (!st?.currentTask.isNullOrBlank()) {
                                Text("› ${st?.currentTask}", color = accent, fontSize = 10.sp)
                            }
                        }
                        LuminousBadge(st?.state?.name ?: "IDLE", stateColor, pulsing = st?.state == AgentRuntimeState.EXECUTING)
                    }
                }
            }
        }
    }
}
