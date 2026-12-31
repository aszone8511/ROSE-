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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors

@Composable
fun VirtualOfficeScreen(
    registry: RoseEcosystemRegistry
) {
    val statuses by registry.statusesFlow.collectAsState()
    val events by registry.eventBus.eventsFlow.collectAsState()
    var selectedDept by remember { mutableStateOf<DepartmentSpec?>(null) }

    val transition = rememberInfiniteTransition(label = "office-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing), RepeatMode.Restart),
        label = "packet"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 78.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("VIRTUAL AI OFFICE", color = RoseColors.JarvisGold, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("10 Departments • 100 Live Specialist Nodes • Tap any room", color = RoseColors.TextMuted, fontSize = 11.sp)
            }
            Text(
                "${events.size} events",
                color = RoseColors.FridayCyan,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(RoseColors.Glass)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        // Interactive 2D Architectural Floorplan
        GlassCard(
            accent = RoseColors.JarvisGold,
            modifier = Modifier.fillMaxWidth().height(370.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val cols = 2
                            val rows = 5
                            val cellW = size.width / cols.toFloat()
                            val cellH = size.height / rows.toFloat()
                            val col = (offset.x / cellW).toInt().coerceIn(0, cols - 1)
                            val row = (offset.y / cellH).toInt().coerceIn(0, rows - 1)
                            val idx = row * cols + col
                            selectedDept = registry.departments.getOrNull(idx)
                        }
                    }
            ) {
                val cols = 2
                val rows = 5
                val pad = 8f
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
                        color = accent.copy(alpha = if (isSelected) 0.24f else 0.08f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(14f, 14f)
                    )
                    drawRoundRect(
                        color = accent.copy(alpha = if (isSelected) 0.95f else 0.42f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = if (isSelected) 3f else 1.5f)
                    )

                    // Draw individual agent desks/dots inside each department room
                    val dotCols = 8
                    val startX = left + 22f
                    val startY = top + 24f
                    val stepX = (w - 44f) / (dotCols - 1).coerceAtLeast(1)
                    agents.forEachIndexed { aIdx, agent ->
                        val st = statuses[agent.id]?.state ?: com.rose.os.core.agents.AgentRuntimeState.IDLE
                        val cx = startX + (aIdx % dotCols) * stepX
                        val cy = startY + (aIdx / dotCols) * 20f
                        val c = RoseColors.stateColor(st)
                        drawCircle(color = c, radius = if (st == com.rose.os.core.agents.AgentRuntimeState.IDLE) 4.8f else 6.8f, center = Offset(cx, cy))
                    }
                }

                // Draw live animated communication packets between recent agents/departments
                val recent = events.takeLast(8)
                recent.forEachIndexed { i, ev ->
                    val fromDept = ev.fromNodeId.substringBefore("-")
                    val toDept = ev.toNodeId.substringBefore("-")
                    val start = roomCenters[fromDept] ?: Offset(size.width / 2f, 6f)
                    val end = roomCenters[toDept] ?: Offset(size.width / 2f, size.height - 6f)
                    drawLine(
                        color = RoseColors.stateColor(ev.state).copy(alpha = 0.25f),
                        start = start,
                        end = end,
                        strokeWidth = 2f
                    )
                    val t = (pulse + i * 0.17f) % 1f
                    val px = start.x + (end.x - start.x) * t
                    val py = start.y + (end.y - start.y) * t
                    drawCircle(
                        color = RoseColors.stateColor(ev.state),
                        radius = 4.5f,
                        center = Offset(px, py)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Department chips row (also tappable for clear labels!)
        if (selectedDept == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(registry.departments) { dept ->
                    val agents = registry.subAgentsForDepartment(dept.id)
                    val accent = Color(dept.accentHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(RoseColors.Glass)
                            .border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                            .clickable { selectedDept = dept }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dept.name, color = RoseColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Core: ${dept.primaryCore.name} • ${dept.description}", color = RoseColors.TextMuted, fontSize = 10.sp, maxLines = 1)
                        }
                        Text("${agents.size}", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
                    Text(dept.name, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("${agents.size} specialist agents • Reports to ${dept.primaryCore.name}", color = RoseColors.TextMuted, fontSize = 11.sp)
                }
                Button(
                    onClick = { selectedDept = null },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseColors.Glass)
                ) {
                    Text("All Rooms", fontSize = 11.sp, color = RoseColors.TextPrimary)
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(agents, key = { it.id }) { agent ->
                    val st = statuses[agent.id]
                    val stateColor = RoseColors.stateColor(st?.state ?: com.rose.os.core.agents.AgentRuntimeState.IDLE)
                    GlassCard(accent = stateColor, cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(agent.name, color = RoseColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(st?.state?.name ?: "IDLE", color = stateColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(agent.role, color = RoseColors.TextMuted, fontSize = 11.sp)
                            if (!st?.currentTask.isNullOrBlank()) {
                                Text("Task: ${st?.currentTask}", color = accent, fontSize = 10.sp)
                            }
                            Text("Tools: ${agent.assignedTools.joinToString()}", color = RoseColors.TextMuted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}
