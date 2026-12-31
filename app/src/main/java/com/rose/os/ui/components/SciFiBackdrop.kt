package com.rose.os.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.ui.theme.RoseColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class StarDot(val x: Float, val y: Float, val radius: Float, val speed: Float, val alpha: Float)

@Composable
fun SciFiBackdrop(
    accent: Color,
    speedMultiplier: Float = 1f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val stars = remember {
        val rng = Random(2026)
        List(52) {
            StarDot(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radius = 1.1f + rng.nextFloat() * 2.4f,
                speed = 0.08f + rng.nextFloat() * 0.25f,
                alpha = 0.16f + rng.nextFloat() * 0.45f
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "backdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (18000 / speedMultiplier.coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "star-phase"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.16f), RoseColors.Space, RoseColors.Void),
                    radius = 1350f
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            stars.forEach { star ->
                val py = ((star.y + phase * star.speed) % 1f) * size.height
                val px = (star.x + sin((phase * 2 * PI + star.y * 8)).toFloat() * 0.012f) * size.width
                drawCircle(
                    color = accent.copy(alpha = star.alpha * 0.7f),
                    radius = star.radius,
                    center = Offset(px.coerceIn(0f, size.width), py)
                )
            }
            // Subtle horizon grid rings
            val center = Offset(size.width / 2f, size.height * 0.45f)
            drawCircle(
                color = accent.copy(alpha = 0.06f),
                radius = size.minDimension * 0.62f,
                center = center,
                style = Stroke(width = 1.2f)
            )
            drawCircle(
                color = accent.copy(alpha = 0.04f),
                radius = size.minDimension * 0.88f,
                center = center,
                style = Stroke(width = 1f)
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    accent: Color = RoseColors.GlassBorder,
    cornerRadius: Dp = 20.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(RoseColors.Glass)
            .border(1.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(cornerRadius)),
        content = content
    )
}

@Composable
fun AnimatedCoreOrb(
    coreAgent: CoreAgentId,
    state: AgentRuntimeState,
    glowIntensity: Float = 0.8f,
    speedMultiplier: Float = 1f,
    modifier: Modifier = Modifier
) {
    val primary = RoseColors.accentFor(coreAgent)
    val secondary = RoseColors.secondaryFor(coreAgent)
    val activeBoost = when (state) {
        AgentRuntimeState.EXECUTING -> 2.1f
        AgentRuntimeState.THINKING -> 1.6f
        AgentRuntimeState.ERROR -> 1.9f
        else -> 1f
    }
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (11000 / (speedMultiplier * activeBoost).coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "orb-spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (2600 / activeBoost).toInt()),
            RepeatMode.Reverse
        ),
        label = "orb-pulse"
    )

    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.42f

        // Halo glow
        drawCircle(
            brush = Brush.radialGradient(
                listOf(primary.copy(alpha = 0.38f * glowIntensity), Color.Transparent),
                center = c,
                radius = r * 1.45f * pulse
            ),
            radius = r * 1.45f * pulse,
            center = c
        )

        // Outer orbital arcs
        drawArc(
            color = primary.copy(alpha = 0.85f),
            startAngle = spin,
            sweepAngle = if (coreAgent == CoreAgentId.ULTRON) 75f else 135f,
            useCenter = false,
            style = Stroke(width = 5f, cap = StrokeCap.Round)
        )
        drawArc(
            color = secondary.copy(alpha = 0.65f),
            startAngle = -spin * 1.35f + 60f,
            sweepAngle = if (coreAgent == CoreAgentId.JARVIS) 110f else 90f,
            useCenter = false,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )

        // Dotted orbital ticks
        val tickCount = when (coreAgent) {
            CoreAgentId.JARVIS -> 16
            CoreAgentId.ULTRON -> 8
            CoreAgentId.FRIDAY -> 12
            CoreAgentId.ROSE -> 20
        }
        for (i in 0 until tickCount) {
            val deg = (i * 360f / tickCount) + spin * 0.25f
            val rad = deg * PI / 180.0
            val px = c.x + cos(rad).toFloat() * (r * 0.83f)
            val py = c.y + sin(rad).toFloat() * (r * 0.83f)
            drawCircle(
                color = (if (i % 2 == 0) primary else secondary).copy(alpha = 0.6f),
                radius = if (i % 4 == 0) 3.5f else 2f,
                center = Offset(px, py)
            )
        }

        // Core sphere
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.9f), primary, primary.copy(alpha = 0.18f)),
                center = c,
                radius = r * 0.56f * pulse
            ),
            radius = r * 0.56f * pulse,
            center = c
        )
    }
}
