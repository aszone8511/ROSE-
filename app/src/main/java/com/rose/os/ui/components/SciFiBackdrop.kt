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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class DeepStar(val x: Float, val y: Float, val r: Float, val speed: Float, val alpha: Float, val warm: Boolean)

@Composable
fun SciFiBackdrop(
    accent: Color,
    speedMultiplier: Float = 1f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val stars = remember {
        val rng = Random(3030)
        List(44) {
            DeepStar(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                r = 0.9f + rng.nextFloat() * 2.1f,
                speed = 0.03f + rng.nextFloat() * 0.14f,
                alpha = 0.10f + rng.nextFloat() * 0.36f,
                warm = rng.nextBoolean()
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "aura-bg")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (28000 / speedMultiplier.coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "bg-phase"
    )
    val scan by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "scanline"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.20f), Color(0xFF060B16), RoseColors.Void),
                    radius = 1380f
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * 0.43f)

            // Secondary subtle atmospheric nebula bloom at bottom edge
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.09f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.96f),
                    radius = size.width * 0.85f
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.5f, size.height * 0.96f)
            )

            // Precision astrolabe hairline rings engraved into OLED space
            drawCircle(accent.copy(alpha = 0.065f), radius = size.minDimension * 0.46f, center = c, style = Stroke(1f))
            drawCircle(accent.copy(alpha = 0.04f), radius = size.minDimension * 0.72f, center = c, style = Stroke(0.8f))
            drawCircle(Color.White.copy(alpha = 0.025f), radius = size.minDimension * 0.96f, center = c, style = Stroke(0.6f))

            // Subtle sweeping radar scanline
            val sy = scan * size.height
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, accent.copy(alpha = 0.045f), Color.Transparent),
                    startY = sy - 50f,
                    endY = sy + 50f
                ),
                topLeft = Offset(0f, sy - 50f),
                size = Size(size.width, 100f)
            )

            // Drifting parallax starfield
            stars.forEach { s ->
                val py = ((s.y + phase * s.speed) % 1f) * size.height
                val px = (s.x + sin(phase * 2 * PI + s.y * 5).toFloat() * 0.008f) * size.width
                val dotColor = if (s.warm) Color.White else accent
                drawCircle(
                    color = dotColor.copy(alpha = s.alpha * (0.65f + 0.35f * sin(phase * 6 * PI + s.x * 12).toFloat())),
                    radius = s.r,
                    center = Offset(px.coerceIn(0f, size.width), py)
                )
            }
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
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xE00C1324), Color(0xCC070B15))
                )
            )
            .border(
                width = 0.8.dp,
                brush = Brush.linearGradient(
                    colors = listOf(accent.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f), accent.copy(alpha = 0.22f))
                ),
                shape = shape
            )
            .drawBehind {
                // Top specular glass sheen
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.045f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.32f
                    )
                )
                if (showBrackets) {
                    val len = 14.dp.toPx()
                    val st = 1.8.dp.toPx()
                    val c = accent.copy(alpha = 0.9f)
                    drawLine(c, Offset(0f, st), Offset(len, st), st)
                    drawLine(c, Offset(st, 0f), Offset(st, len), st)
                    drawLine(c, Offset(size.width - len, st), Offset(size.width, st), st)
                    drawLine(c, Offset(size.width - st, 0f), Offset(size.width - st, len), st)
                    drawLine(c, Offset(0f, size.height - st), Offset(len, size.height - st), st)
                    drawLine(c, Offset(st, size.height - len), Offset(st, size.height), st)
                    drawLine(c, Offset(size.width - len, size.height - st), Offset(size.width, size.height - st), st)
                    drawLine(c, Offset(size.width - st, size.height - len), Offset(size.width - st, size.height), st)
                }
            },
        content = content
    )
}

@Composable
fun LuminousBadge(
    text: String,
    color: Color,
    pulsing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "led")
    val alpha by transition.animateFloat(
        initialValue = if (pulsing) 0.35f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "led-alpha"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.5.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = alpha))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
    }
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
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xD9050912))
            .border(0.9.dp, accent.copy(alpha = 0.38f), shape)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = RoseColors.TextMuted.copy(alpha = 0.8f), fontSize = 12.5.sp, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(color = RoseColors.TextPrimary, fontSize = 12.5.sp),
            cursorBrush = SolidColor(accent),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun StreamingTypewriterText(
    fullText: String,
    animate: Boolean,
    color: Color = RoseColors.TextPrimary,
    fontSizeSp: Float = 13f
) {
    var visibleChars by remember(fullText, animate) {
        mutableIntStateOf(if (animate) 0 else fullText.length)
    }
    LaunchedEffect(fullText, animate) {
        if (!animate) {
            visibleChars = fullText.length
            return@LaunchedEffect
        }
        val step = (fullText.length / 48).coerceAtLeast(2)
        while (visibleChars < fullText.length) {
            visibleChars = (visibleChars + step).coerceAtMost(fullText.length)
            delay(16)
        }
    }
    Text(
        text = fullText.take(visibleChars),
        color = color,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp + 6f).sp
    )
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
        animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart),
        label = "wave-phase"
    )
    Row(
        modifier = modifier.height(30.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 13) {
            val envelope = 1f - kotlin.math.abs(i - 6) / 7f
            val wave = ((sin(phase + i * 0.65f) + 1f) / 2f).coerceIn(0.15f, 1f)
            val h = (5f + 24f * wave * envelope * rmsLevel.coerceAtLeast(0.45f)).dp
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.verticalGradient(listOf(Color.White, accent)))
            )
        }
    }
}

/**
 * 4-layer volumetric Stark Arc Reactor orb with distinct geometry for ROSE, FRIDAY, JARVIS, and ULTRON.
 */
@Composable
fun AnimatedCoreOrb(
    coreAgent: CoreAgentId,
    state: AgentRuntimeState,
    glowIntensity: Float = 0.9f,
    speedMultiplier: Float = 1f,
    modifier: Modifier = Modifier
) {
    val primary = RoseColors.accentFor(coreAgent)
    val secondary = RoseColors.secondaryFor(coreAgent)
    val activeBoost = when (state) {
        AgentRuntimeState.EXECUTING -> 2.3f
        AgentRuntimeState.THINKING -> 1.7f
        AgentRuntimeState.ERROR -> 2.0f
        else -> 1f
    }
    val transition = rememberInfiniteTransition(label = "reactor")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (11000 / (speedMultiplier * activeBoost).coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (2400 / activeBoost).toInt()),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.43f

        // 1. Volumetric outer plasma bloom
        drawCircle(
            brush = Brush.radialGradient(
                listOf(primary.copy(alpha = 0.45f * glowIntensity), primary.copy(alpha = 0.14f * glowIntensity), Color.Transparent),
                center = c,
                radius = r * 1.48f * pulse
            ),
            radius = r * 1.48f * pulse,
            center = c
        )

        // 2. Outer calibrated hairline compass
        drawCircle(primary.copy(alpha = 0.22f), radius = r * 1.02f, center = c, style = Stroke(1f))

        // 3. Unique geometric turbine blades per core agent
        when (coreAgent) {
            CoreAgentId.ULTRON -> {
                val path = Path()
                for (i in 0..8) {
                    val a = ((i * 45f) + spin * 0.55f) * PI / 180.0
                    val p = Offset(c.x + cos(a).toFloat() * r * 0.92f, c.y + sin(a).toFloat() * r * 0.92f)
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, color = primary.copy(alpha = 0.72f), style = Stroke(2.2f))
                for (i in 0 until 4) {
                    drawArc(primary, startAngle = spin + i * 90f, sweepAngle = 42f, useCenter = false, style = Stroke(5f))
                }
            }
            CoreAgentId.JARVIS -> {
                for (i in 0 until 3) {
                    drawArc(primary.copy(alpha = 0.9f), startAngle = spin + i * 120f, sweepAngle = 82f, useCenter = false, style = Stroke(4.8f, cap = StrokeCap.Round))
                }
                for (i in 0 until 6) {
                    drawArc(secondary.copy(alpha = 0.72f), startAngle = -spin * 1.4f + i * 60f, sweepAngle = 32f, useCenter = false, style = Stroke(3f))
                }
            }
            CoreAgentId.FRIDAY -> {
                for (i in 0 until 2) {
                    drawArc(primary.copy(alpha = 0.95f), startAngle = spin + i * 180f, sweepAngle = 115f, useCenter = false, style = Stroke(5f, cap = StrokeCap.Round))
                }
                // Tactical crosshair lines
                val ch = r * 1.08f
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x - ch, c.y), Offset(c.x - r * 0.65f, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x + r * 0.65f, c.y), Offset(c.x + ch, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y - ch), Offset(c.x, c.y - r * 0.65f), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y + r * 0.65f), Offset(c.x, c.y + ch), 1.8f)
            }
            CoreAgentId.ROSE -> {
                // Organic counter-rotating harmonic petal arcs
                drawArc(primary.copy(alpha = 0.92f), startAngle = spin, sweepAngle = 155f, useCenter = false, style = Stroke(5.5f, cap = StrokeCap.Round))
                drawArc(secondary.copy(alpha = 0.72f), startAngle = -spin * 1.25f + 40f, sweepAngle = 128f, useCenter = false, style = Stroke(3.2f, cap = StrokeCap.Round))
                drawArc(primary.copy(alpha = 0.48f), startAngle = spin * 1.7f + 200f, sweepAngle = 90f, useCenter = false, style = Stroke(2.2f, cap = StrokeCap.Round))
            }
        }

        // 4. Precision orbital tick ring
        val ticks = 24
        for (i in 0 until ticks) {
            val deg = (i * 360f / ticks) + spin * 0.18f
            val rad = deg * PI / 180.0
            val rIn = if (i % 6 == 0) r * 0.72f else if (i % 3 == 0) r * 0.76f else r * 0.80f
            val rOut = r * 0.84f
            drawLine(
                color = (if (i % 3 == 0) primary else secondary).copy(alpha = if (i % 6 == 0) 0.9f else 0.36f),
                start = Offset(c.x + cos(rad).toFloat() * rIn, c.y + sin(rad).toFloat() * rIn),
                end = Offset(c.x + cos(rad).toFloat() * rOut, c.y + sin(rad).toFloat() * rOut),
                strokeWidth = if (i % 6 == 0) 2.4f else 1.2f
            )
        }

        // 5. Incandescent plasma core with inner specular iris
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f), secondary.copy(alpha = 0.8f), primary, primary.copy(alpha = 0.10f)),
                center = c,
                radius = r * 0.56f * pulse
            ),
            radius = r * 0.56f * pulse,
            center = c
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.45f),
            radius = r * 0.46f * pulse,
            center = c,
            style = Stroke(1f)
        )
    }
}
