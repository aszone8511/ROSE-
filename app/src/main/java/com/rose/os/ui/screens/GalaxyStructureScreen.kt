package com.rose.os.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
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

private data class ProjectedNode(val x: Float, val y: Float, val depth: Float)

@Composable
fun GalaxyStructureScreen(
    registry: RoseEcosystemRegistry
) {
    val statuses by registry.statusesFlow.collectAsState()
    val events by registry.eventBus.eventsFlow.collectAsState()
    var yawOffset by remember { mutableFloatStateOf(0f) }
    var tilt by remember { mutableFloatStateOf(0.45f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var autoOrbit by remember { mutableStateOf(true) }

    val transition = rememberInfiniteTransition(label = "galaxy")
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit"
    )

    val effectiveYaw = yawOffset + if (autoOrbit) orbitAngle else 0f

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
                Text("NEURAL GALAXY", color = Color(0xFFC084FC), fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("1 ROSE • 3 Core • 10 Depts • 100 Sub-Agents (drag to rotate)", color = RoseColors.TextMuted, fontSize = 11.sp)
            }
            OutlinedButton(onClick = { autoOrbit = !autoOrbit }) {
                Text(if (autoOrbit) "Pause" else "Orbit", fontSize = 11.sp, color = RoseColors.TextPrimary)
            }
        }

        Spacer(Modifier.height(8.dp))

        GlassCard(
            accent = Color(0xFFA78BFA),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures { _, dragAmount ->
                            yawOffset += dragAmount.x * 0.008f
                            tilt = (tilt + dragAmount.y * 0.005f).coerceIn(0.15f, 1.35f)
                        }
                    }
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.42f * zoom
                val nodePositions = mutableMapOf<String, ProjectedNode>()

                fun project(rx: Float, ry: Float, rz: Float): ProjectedNode {
                    val rotX = rx * cos(effectiveYaw) - rz * sin(effectiveYaw)
                    val rotZ = rx * sin(effectiveYaw) + rz * cos(effectiveYaw)
                    val py = ry * cos(tilt) - rotZ * sin(tilt)
                    val pz = ry * sin(tilt) + rotZ * cos(tilt)
                    val scale = 1f / (1f + pz / 900f).coerceAtLeast(0.45f)
                    return ProjectedNode(center.x + rotX * scale, center.y + py * scale, pz)
                }

                // ROSE central star
                val roseNode = project(0f, 0f, 0f)
                nodePositions[CoreAgentId.ROSE.nodeId] = roseNode

                // 3 primary core branches
                registry.coreAgents.forEachIndexed { idx, core ->
                    val angle = idx * (2 * PI / 3.0)
                    val r = baseRadius * 0.34f
                    val p = project((cos(angle) * r).toFloat(), sin(angle * 2).toFloat() * 14f, (sin(angle) * r).toFloat())
                    nodePositions[core.id.nodeId] = p

                    drawLine(
                        color = RoseColors.accentFor(core.id).copy(alpha = 0.5f),
                        start = Offset(roseNode.x, roseNode.y),
                        end = Offset(p.x, p.y),
                        strokeWidth = 3f
                    )
                }

                // 10 department clusters
                registry.departments.forEachIndexed { dIdx, dept ->
                    val angle = dIdx * (2 * PI / registry.departments.size)
                    val r = baseRadius * 0.70f
                    val elev = if (dIdx % 2 == 0) 24f else -24f
                    val dp = project((cos(angle) * r).toFloat(), elev, (sin(angle) * r).toFloat())
                    nodePositions[dept.id] = dp
                    val parent = nodePositions[dept.primaryCore.nodeId] ?: roseNode
                    val dColor = Color(dept.accentHex)

                    drawLine(
                        color = dColor.copy(alpha = 0.32f),
                        start = Offset(parent.x, parent.y),
                        end = Offset(dp.x, dp.y),
                        strokeWidth = 1.8f
                    )

                    // 100 sub-agents orbiting their department cluster
                    val subs = registry.subAgentsForDepartment(dept.id)
                    subs.forEachIndexed { sIdx, sub ->
                        val sa = sIdx * (2 * PI / subs.size.coerceAtLeast(1)) + angle
                        val sr = baseRadius * 0.16f + (sIdx % 3) * 8f
                        val sp = project(
                            (cos(angle) * r + cos(sa) * sr).toFloat(),
                            elev + sin(sa * 2).toFloat() * 18f,
                            (sin(angle) * r + sin(sa) * sr).toFloat()
                        )
                        nodePositions[sub.id] = sp
                        val st = statuses[sub.id]?.state ?: AgentRuntimeState.IDLE
                        drawLine(
                            color = dColor.copy(alpha = 0.14f),
                            start = Offset(dp.x, dp.y),
                            end = Offset(sp.x, sp.y),
                            strokeWidth = 0.9f
                        )
                        drawCircle(
                            color = if (st == AgentRuntimeState.IDLE) dColor.copy(alpha = 0.72f) else RoseColors.stateColor(st),
                            radius = if (st == AgentRuntimeState.IDLE) 3.8f else 6f,
                            center = Offset(sp.x, sp.y)
                        )
                    }

                    // Department hub node
                    drawCircle(
                        color = dColor,
                        radius = 8.5f,
                        center = Offset(dp.x, dp.y)
                    )
                }

                // Pulse active connections from real event bus
                events.takeLast(12).forEach { ev ->
                    val a = nodePositions[ev.fromNodeId]
                    val b = nodePositions[ev.toNodeId]
                    if (a != null && b != null) {
                        drawLine(
                            color = RoseColors.stateColor(ev.state).copy(alpha = 0.75f),
                            start = Offset(a.x, a.y),
                            end = Offset(b.x, b.y),
                            strokeWidth = 2.6f
                        )
                    }
                }

                // Core agent spheres on top
                registry.coreAgents.forEach { core ->
                    val p = nodePositions[core.id.nodeId] ?: return@forEach
                    val c = RoseColors.accentFor(core.id)
                    drawCircle(c.copy(alpha = 0.35f), radius = 22f, center = Offset(p.x, p.y))
                    drawCircle(c, radius = 11f, center = Offset(p.x, p.y))
                }

                // Central ROSE star glow
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White, RoseColors.RosePrimary, Color.Transparent),
                        center = Offset(roseNode.x, roseNode.y),
                        radius = 38f
                    ),
                    radius = 38f,
                    center = Offset(roseNode.x, roseNode.y)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Expand", color = RoseColors.TextMuted, fontSize = 11.sp)
            Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 0.65f..1.45f, modifier = Modifier.weight(1f))
            Text("${"%.2f".format(zoom)}x", color = RoseColors.TextPrimary, fontSize = 11.sp)
        }
        Text(
            "Pink core: ROSE • Cyan: FRIDAY • Gold: JARVIS • Crimson: ULTRON • 10 colored clusters: 100 agents",
            color = RoseColors.TextMuted,
            fontSize = 10.sp
        )
    }
}
