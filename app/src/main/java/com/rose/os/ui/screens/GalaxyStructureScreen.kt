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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class ZNode(
    val id: String,
    val label: String?,
    val x: Float,
    val y: Float,
    val depth: Float,
    val scale: Float,
    val radius: Float,
    val color: Color,
    val glow: Boolean
)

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

    val transition = rememberInfiniteTransition(label = "galaxy-aura")
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(28000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit"
    )
    val effectiveYaw = yawOffset + if (autoOrbit) orbitAngle else 0f

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("NEURAL GALAXY · 114 NODES", color = RoseColors.NeuralViolet, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text("Z-buffered 3D orbit · drag anywhere to spin", color = RoseColors.TextMuted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GalaxyToggle(if (showLabels) "Labels" else "Clean", showLabels, RoseColors.FridayCyan) { showLabels = !showLabels }
                GalaxyToggle(if (autoOrbit) "Orbit" else "Pause", autoOrbit, RoseColors.RosePrimary) { autoOrbit = !autoOrbit }
            }
        }

        Spacer(Modifier.height(7.dp))

        GlassCard(
            accent = RoseColors.NeuralViolet,
            showBrackets = true,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures { _, drag ->
                            yawOffset += drag.x * 0.008f
                            tilt = (tilt + drag.y * 0.005f).coerceIn(0.14f, 1.32f)
                        }
                    }
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.42f * zoom

                // Orbital reference ellipses
                drawOval(
                    color = RoseColors.RosePrimary.copy(alpha = 0.09f),
                    topLeft = Offset(center.x - baseRadius * 0.36f, center.y - baseRadius * 0.36f * sin(tilt).coerceAtLeast(0.25f)),
                    size = Size(baseRadius * 0.72f, baseRadius * 0.72f * sin(tilt).coerceAtLeast(0.25f)),
                    style = Stroke(1f)
                )
                drawOval(
                    color = Color.White.copy(alpha = 0.06f),
                    topLeft = Offset(center.x - baseRadius * 0.74f, center.y - baseRadius * 0.74f * sin(tilt).coerceAtLeast(0.25f)),
                    size = Size(baseRadius * 1.48f, baseRadius * 1.48f * sin(tilt).coerceAtLeast(0.25f)),
                    style = Stroke(1f)
                )

                fun project(rx: Float, ry: Float, rz: Float): Triple<Float, Float, Pair<Float, Float>> {
                    val rotX = rx * cos(effectiveYaw) - rz * sin(effectiveYaw)
                    val rotZ = rx * sin(effectiveYaw) + rz * cos(effectiveYaw)
                    val py = ry * cos(tilt) - rotZ * sin(tilt)
                    val pz = ry * sin(tilt) + rotZ * cos(tilt)
                    val scale = 1f / (1f + pz / 860f).coerceAtLeast(0.45f)
                    return Triple(center.x + rotX * scale, center.y + py * scale, pz to scale)
                }

                val nodes = mutableListOf<ZNode>()
                val posMap = mutableMapOf<String, Offset>()
                val edges = mutableListOf<Triple<Offset, Offset, Color>>()

                val (rx, ry, rMeta) = project(0f, 0f, 0f)
                val rosePos = Offset(rx, ry)
                posMap[CoreAgentId.ROSE.nodeId] = rosePos
                nodes.add(ZNode(CoreAgentId.ROSE.nodeId, "ROSE", rx, ry, rMeta.first, rMeta.second, 13f, RoseColors.RosePrimary, true))

                registry.coreAgents.forEachIndexed { idx, core ->
                    val angle = idx * (2 * PI / 3.0)
                    val r = baseRadius * 0.36f
                    val (cx, cy, cm) = project((cos(angle) * r).toFloat(), sin(angle * 2).toFloat() * 14f, (sin(angle) * r).toFloat())
                    val p = Offset(cx, cy)
                    posMap[core.id.nodeId] = p
                    val c = RoseColors.accentFor(core.id)
                    edges.add(Triple(rosePos, p, c.copy(alpha = 0.55f)))
                    nodes.add(ZNode(core.id.nodeId, core.name, cx, cy, cm.first, cm.second, 9.5f, c, true))
                }

                registry.departments.forEachIndexed { dIdx, dept ->
                    val angle = dIdx * (2 * PI / registry.departments.size)
                    val r = baseRadius * 0.74f
                    val elev = if (dIdx % 2 == 0) 26f else -26f
                    val (dx, dy, dm) = project((cos(angle) * r).toFloat(), elev, (sin(angle) * r).toFloat())
                    val dp = Offset(dx, dy)
                    posMap[dept.id] = dp
                    val dColor = Color(dept.accentHex)
                    val parent = posMap[dept.primaryCore.nodeId] ?: rosePos
                    edges.add(Triple(parent, dp, dColor.copy(alpha = 0.30f)))
                    nodes.add(ZNode(dept.id, dept.shortName, dx, dy, dm.first, dm.second, 7.2f, dColor, true))

                    val subs = registry.subAgentsForDepartment(dept.id)
                    subs.forEachIndexed { sIdx, sub ->
                        val sa = sIdx * (2 * PI / subs.size.coerceAtLeast(1)) + angle
                        val sr = baseRadius * 0.16f + (sIdx % 3) * 8f
                        val (sx, sy, sm) = project(
                            (cos(angle) * r + cos(sa) * sr).toFloat(),
                            elev + sin(sa * 2).toFloat() * 16f,
                            (sin(angle) * r + sin(sa) * sr).toFloat()
                        )
                        val sp = Offset(sx, sy)
                        posMap[sub.id] = sp
                        val st = statuses[sub.id]?.state ?: AgentRuntimeState.IDLE
                        edges.add(Triple(dp, sp, dColor.copy(alpha = 0.11f)))
                        nodes.add(ZNode(sub.id, null, sx, sy, sm.first, sm.second, if (st == AgentRuntimeState.IDLE) 3.2f else 5.4f, if (st == AgentRuntimeState.IDLE) dColor else RoseColors.stateColor(st), st != AgentRuntimeState.IDLE))
                    }
                }

                // Structural edges
                edges.forEach { (a, b, color) -> drawLine(color, a, b, strokeWidth = 1.2f) }

                // Live event arcs
                events.takeLast(12).forEach { ev ->
                    val a = posMap[ev.fromNodeId]
                    val b = posMap[ev.toNodeId]
                    if (a != null && b != null) {
                        drawLine(RoseColors.stateColor(ev.state).copy(alpha = 0.85f), a, b, strokeWidth = 2.4f)
                    }
                }

                // Depth-sorted Z-buffer render: far nodes dim, near nodes razor sharp!
                nodes.sortedByDescending { it.depth }.forEach { node ->
                    val depthAlpha = (0.35f + 0.65f * ((node.scale - 0.5f) / 0.9f)).coerceIn(0.28f, 1f)
                    val pos = Offset(node.x, node.y)
                    val r = node.radius * node.scale
                    if (node.glow) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(node.color.copy(alpha = 0.55f * depthAlpha), Color.Transparent),
                                center = pos,
                                radius = r * 2.8f
                            ),
                            radius = r * 2.8f,
                            center = pos
                        )
                    }
                    drawCircle(node.color.copy(alpha = depthAlpha), radius = r, center = pos)
                    if (node.id == CoreAgentId.ROSE.nodeId) {
                        drawCircle(Color.White.copy(alpha = 0.9f), radius = r * 0.42f, center = pos)
                    }
                    if (showLabels && node.label != null) {
                        val isCore = node.id in setOf("rose", "friday", "jarvis", "ultron")
                        val layout = textMeasurer.measure(
                            node.label,
                            TextStyle(
                                color = (if (isCore) Color.White else node.color).copy(alpha = depthAlpha),
                                fontSize = (if (isCore) 9.5f else 8f).sp,
                                fontWeight = if (isCore) FontWeight.Bold else FontWeight.SemiBold
                            )
                        )
                        drawText(layout, topLeft = Offset(node.x - layout.size.width / 2f, node.y + r + 3f))
                    }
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
                colors = SliderDefaults.colors(thumbColor = RoseColors.NeuralViolet, activeTrackColor = RoseColors.NeuralViolet),
                modifier = Modifier.weight(1f)
            )
            Text("${"%.2f".format(zoom)}x", color = RoseColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun GalaxyToggle(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = if (active) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .border(0.8.dp, if (active) color else RoseColors.GlassBorder, RoundedCornerShape(11.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    )
}
