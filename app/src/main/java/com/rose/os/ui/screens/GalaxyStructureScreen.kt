package com.rose.os.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class ProjectedNode(val x: Float, val y: Float, val depth: Float, val scale: Float)

@Composable
fun GalaxyStructureScreen(registry: RoseEcosystemRegistry) {
    val statuses by registry.statusesFlow.collectAsState()
    val events by registry.eventBus.eventsFlow.collectAsState()
    val textMeasurer = rememberTextMeasurer()

    var yawOffset by remember { mutableFloatStateOf(0f) }
    var tilt by remember { mutableFloatStateOf(0.46f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var autoOrbit by remember { mutableStateOf(true) }
    var showLabels by remember { mutableStateOf(true) }

    val transition = rememberInfiniteTransition(label = "galaxy")
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit"
    )
    val effectiveYaw = yawOffset + if (autoOrbit) orbitAngle else 0f

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("3D NEURAL GALAXY • 114 NODES", color = Color(0xFFC084FC), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToggleBadge(if (showLabels) "Labels ON" else "Labels OFF", showLabels, RoseColors.FridayCyan) { showLabels = !showLabels }
                ToggleBadge(if (autoOrbit) "Orbiting" else "Paused", autoOrbit, RoseColors.RosePrimary) { autoOrbit = !autoOrbit }
            }
        }

        Spacer(Modifier.height(6.dp))

        GlassCard(
            accent = Color(0xFFA78BFA),
            showBrackets = true,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures { _, drag ->
                            yawOffset += drag.x * 0.008f
                            tilt = (tilt + drag.y * 0.005f).coerceIn(0.15f, 1.32f)
                        }
                    }
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.41f * zoom
                val nodePositions = mutableMapOf<String, ProjectedNode>()

                fun project(rx: Float, ry: Float, rz: Float): ProjectedNode {
                    val rotX = rx * cos(effectiveYaw) - rz * sin(effectiveYaw)
                    val rotZ = rx * sin(effectiveYaw) + rz * cos(effectiveYaw)
                    val py = ry * cos(tilt) - rotZ * sin(tilt)
                    val pz = ry * sin(tilt) + rotZ * cos(tilt)
                    val scale = 1f / (1f + pz / 900f).coerceAtLeast(0.45f)
                    return ProjectedNode(center.x + rotX * scale, center.y + py * scale, pz, scale)
                }

                // ROSE central star
                val roseNode = project(0f, 0f, 0f)
                nodePositions[CoreAgentId.ROSE.nodeId] = roseNode

                // 3 primary branches
                registry.coreAgents.forEachIndexed { idx, core ->
                    val angle = idx * (2 * PI / 3.0)
                    val r = baseRadius * 0.36f
                    val p = project((cos(angle) * r).toFloat(), sin(angle * 2).toFloat() * 14f, (sin(angle) * r).toFloat())
                    nodePositions[core.id.nodeId] = p
                    drawLine(RoseColors.accentFor(core.id).copy(alpha = 0.56f), Offset(roseNode.x, roseNode.y), Offset(p.x, p.y), strokeWidth = 2.8f)
                }

                // 10 department clusters + 100 sub-agents
                registry.departments.forEachIndexed { dIdx, dept ->
                    val angle = dIdx * (2 * PI / registry.departments.size)
                    val r = baseRadius * 0.74f
                    val elev = if (dIdx % 2 == 0) 26f else -26f
                    val dp = project((cos(angle) * r).toFloat(), elev, (sin(angle) * r).toFloat())
                    nodePositions[dept.id] = dp
                    val parent = nodePositions[dept.primaryCore.nodeId] ?: roseNode
                    val dColor = Color(dept.accentHex)

                    drawLine(dColor.copy(alpha = 0.34f), Offset(parent.x, parent.y), Offset(dp.x, dp.y), strokeWidth = 1.6f)

                    val subs = registry.subAgentsForDepartment(dept.id)
                    subs.forEachIndexed { sIdx, sub ->
                        val sa = sIdx * (2 * PI / subs.size.coerceAtLeast(1)) + angle
                        val sr = baseRadius * 0.16f + (sIdx % 3) * 8f
                        val sp = project(
                            (cos(angle) * r + cos(sa) * sr).toFloat(),
                            elev + sin(sa * 2).toFloat() * 16f,
                            (sin(angle) * r + sin(sa) * sr).toFloat()
                        )
                        nodePositions[sub.id] = sp
                        val st = statuses[sub.id]?.state ?: AgentRuntimeState.IDLE
                        drawLine(dColor.copy(alpha = 0.12f), Offset(dp.x, dp.y), Offset(sp.x, sp.y), strokeWidth = 0.8f)
                        drawCircle(
                            color = if (st == AgentRuntimeState.IDLE) dColor.copy(alpha = 0.72f) else RoseColors.stateColor(st),
                            radius = (if (st == AgentRuntimeState.IDLE) 3.4f else 5.6f) * sp.scale,
                            center = Offset(sp.x, sp.y)
                        )
                    }

                    drawCircle(dColor, radius = 8f * dp.scale, center = Offset(dp.x, dp.y))
                    if (showLabels) {
                        val layout = textMeasurer.measure(
                            dept.shortName,
                            TextStyle(color = dColor.copy(alpha = 0.9f), fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold)
                        )
                        drawText(layout, topLeft = Offset(dp.x - layout.size.width / 2f, dp.y + 10f))
                    }
                }

                // Active communication arcs from event bus
                events.takeLast(12).forEach { ev ->
                    val a = nodePositions[ev.fromNodeId]
                    val b = nodePositions[ev.toNodeId]
                    if (a != null && b != null) {
                        drawLine(RoseColors.stateColor(ev.state).copy(alpha = 0.8f), Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = 2.4f)
                    }
                }

                // Core agent spheres & labels
                registry.coreAgents.forEach { core ->
                    val p = nodePositions[core.id.nodeId] ?: return@forEach
                    val c = RoseColors.accentFor(core.id)
                    drawCircle(c.copy(alpha = 0.32f), radius = 20f * p.scale, center = Offset(p.x, p.y))
                    drawCircle(c, radius = 10f * p.scale, center = Offset(p.x, p.y))
                    if (showLabels) {
                        val layout = textMeasurer.measure(
                            core.name,
                            TextStyle(color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        )
                        drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - 24f))
                    }
                }

                // ROSE central star
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White, RoseColors.RosePrimary, Color.Transparent),
                        center = Offset(roseNode.x, roseNode.y),
                        radius = 36f
                    ),
                    radius = 36f,
                    center = Offset(roseNode.x, roseNode.y)
                )
                if (showLabels) {
                    val layout = textMeasurer.measure("ROSE", TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    drawText(layout, topLeft = Offset(roseNode.x - layout.size.width / 2f, roseNode.y + 18f))
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Expand", color = RoseColors.TextMuted, fontSize = 11.sp)
            Slider(
                value = zoom,
                onValueChange = { zoom = it },
                valueRange = 0.65f..1.45f,
                colors = SliderDefaults.colors(thumbColor = RoseColors.RosePrimary, activeTrackColor = RoseColors.RosePrimary),
                modifier = Modifier.weight(1f)
            )
            Text("${"%.2f".format(zoom)}x", color = RoseColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ToggleBadge(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = if (active) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, if (active) color else RoseColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    )
}
