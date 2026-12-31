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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        List(36) {
            StarDot(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radius = 1.0f + rng.nextFloat() * 2.0f,
                speed = 0.05f + rng.nextFloat() * 0.16f,
                alpha = 0.14f + rng.nextFloat() * 0.36f
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "backdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (26000 / speedMultiplier.coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "star-phase"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.18f), Color(0xFF070C17), RoseColors.Void),
                    radius = 1400f
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            stars.forEach { star ->
                val py = ((star.y + phase * star.speed) % 1f) * size.height
                val px = (star.x + sin((phase * 2 * PI + star.y * 6)).toFloat() * 0.01f) * size.width
                drawCircle(
                    color = accent.copy(alpha = star.alpha * 0.72f),
                    radius = star.radius,
                    center = Offset(px.coerceIn(0f, size.width), py)
                )
            }
            val center = Offset(size.width / 2f, size.height * 0.44f)
            drawCircle(
                color = accent.copy(alpha = 0.05f),
                radius = size.minDimension * 0.54f,
                center = center,
                style = Stroke(width = 1.2f)
            )
            drawCircle(
                color = accent.copy(alpha = 0.035f),
                radius = size.minDimension * 0.84f,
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
    cornerRadius: Dp = 18.dp,
    showBrackets: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color(0xD90A101E))
            .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(cornerRadius))
            .drawBehind {
                if (showBrackets) {
                    val len = 14.dp.toPx()
                    val stroke = 2.dp.toPx()
                    val c = accent.copy(alpha = 0.85f)
                    // Top-left
                    drawLine(c, Offset(0f, stroke), Offset(len, stroke), stroke)
                    drawLine(c, Offset(stroke, 0f), Offset(stroke, len), stroke)
                    // Bottom-right
                    drawLine(c, Offset(size.width - len, size.height - stroke), Offset(size.width, size.height - stroke), stroke)
                    drawLine(c, Offset(size.width - stroke, size.height - len), Offset(size.width - stroke, size.height), stroke)
                }
            },
        content = content
    )
}

@Composable
fun RoseHudInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accent: Color,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    singleLine: Boolean = true
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xB3070D19))
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = RoseColors.TextMuted.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(color = RoseColors.TextPrimary, fontSize = 13.sp),
            cursorBrush = SolidColor(accent),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun VoiceWaveformBar(
    rmsLevel: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "wave-phase"
    )
    Row(
        modifier = modifier.height(26.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 9) {
            val wave = ((sin(phase + i * 0.7f) + 1f) / 2f).coerceIn(0.15f, 1f)
            val h = (6f + 18f * wave * rmsLevel.coerceAtLeast(0.35f)).dp
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(h)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent)
            )
        }
    }
}

@Composable
fun AnimatedCoreOrb(
    coreAgent: CoreAgentId,
    state: AgentRuntimeState,
    glowIntensity: Float = 0.85f,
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
            tween(durationMillis = (11500 / (speedMultiplier * activeBoost).coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "orb-spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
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

        // Halo bloom
        drawCircle(
            brush = Brush.radialGradient(
                listOf(primary.copy(alpha = 0.42f * glowIntensity), Color.Transparent),
                center = c,
                radius = r * 1.48f * pulse
            ),
            radius = r * 1.48f * pulse,
            center = c
        )

        // Subtle inner dashed containment ring
        drawCircle(
            color = primary.copy(alpha = 0.18f),
            radius = r * 0.96f,
            center = c,
            style = Stroke(width = 1.2f)
        )

        // Distinct core agent arc reactor geometry
        val primarySweep = when (coreAgent) {
            CoreAgentId.ULTRON -> 68f
            CoreAgentId.JARVIS -> 115f
            CoreAgentId.FRIDAY -> 148f
            CoreAgentId.ROSE -> 175f
        }
        drawArc(
            color = primary.copy(alpha = 0.92f),
            startAngle = spin,
            sweepAngle = primarySweep,
            useCenter = false,
            style = Stroke(width = 5.5f, cap = StrokeCap.Round)
        )
        drawArc(
            color = primary.copy(alpha = 0.55f),
            startAngle = spin + 180f,
            sweepAngle = primarySweep * 0.55f,
            useCenter = false,
            style = Stroke(width = 4f, cap = StrokeCap.Round)
        )
        drawArc(
            color = secondary.copy(alpha = 0.72f),
            startAngle = -spin * 1.38f + 50f,
            sweepAngle = 92f,
            useCenter = false,
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )

        val tickCount = when (coreAgent) {
            CoreAgentId.JARVIS -> 18
            CoreAgentId.ULTRON -> 8
            CoreAgentId.FRIDAY -> 12
            CoreAgentId.ROSE -> 24
        }
        for (i in 0 until tickCount) {
            val deg = (i * 360f / tickCount) + spin * 0.2f
            val rad = deg * PI / 180.0
            val innerR = if (i % 4 == 0) r * 0.77f else r * 0.82f
            val px = c.x + cos(rad).toFloat() * innerR
            val py = c.y + sin(rad).toFloat() * innerR
            drawCircle(
                color = (if (i % 2 == 0) primary else secondary).copy(alpha = if (i % 4 == 0) 0.85f else 0.45f),
                radius = if (i % 4 == 0) 3.4f else 1.8f,
                center = Offset(px, py)
            )
        }

        // Core plasma sphere
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.92f), primary, primary.copy(alpha = 0.14f)),
                center = c,
                radius = r * 0.54f * pulse
            ),
            radius = r * 0.54f * pulse,
            center = c
        )
    }
}
