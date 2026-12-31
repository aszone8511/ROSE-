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
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private data class MiniParticle(
    val baseAngle: Float,
    val baseRadiusFrac: Float,
    val driftSpeed: Float,
    val orbitSpeed: Float,
    val sizePx: Float,
    val alpha: Float,
    val phaseOffset: Float,
    val isSpark: Boolean,
    val isWhite: Boolean
)

/**
 * APEX v4 kinetic mini-particle background: replaces plain dots with 96 swirling micro-particles,
 * velocity trails, diamond sparks, constellation filaments, and state-reactive vortex physics.
 */
@Composable
fun SciFiBackdrop(
    accent: Color,
    modifier: Modifier = Modifier,
    speedMultiplier: Float = 1f,
    isActive: Boolean = false,
    isListening: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val particles = remember {
        val rng = Random(4040)
        List(96) { idx ->
            MiniParticle(
                baseAngle = rng.nextFloat() * (2f * PI.toFloat()),
                baseRadiusFrac = 0.08f + rng.nextFloat() * 0.92f,
                driftSpeed = 0.35f + rng.nextFloat() * 0.95f,
                orbitSpeed = (if (rng.nextBoolean()) 1f else -1f) * (0.20f + rng.nextFloat() * 0.72f),
                sizePx = if (idx % 7 == 0) 2.8f + rng.nextFloat() * 1.4f else 1.0f + rng.nextFloat() * 1.6f,
                alpha = 0.14f + rng.nextFloat() * 0.56f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                isSpark = idx % 11 == 0,
                isWhite = rng.nextFloat() > 0.62f
            )
        }
    }
    val effectiveSpeed = (speedMultiplier * when {
        isListening -> 1.85f
        isActive -> 1.55f
        else -> 1f
    }).coerceAtLeast(0.4f)

    val transition = rememberInfiniteTransition(label = "apex-particles")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI.toFloat()),
        animationSpec = infiniteRepeatable(
            tween(durationMillis = (26000 / effectiveSpeed).toInt(), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "p-phase"
    )
    val scan by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(8200, easing = LinearEasing), RepeatMode.Restart),
        label = "scanline"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (isActive || isListening) 0.25f else 0.18f), Color(0xFF050A14), RoseColors.Void),
                    radius = 1420f
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * 0.43f)
            val maxR = hypot(size.width, size.height) * 0.56f

            // Subtle atmospheric bloom
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(accent.copy(alpha = if (isListening) 0.14f else 0.08f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.94f),
                    radius = size.width * 0.88f
                ),
                radius = size.width * 0.88f,
                center = Offset(size.width * 0.5f, size.height * 0.94f)
            )

            // Delicate engraved astrolabe rings
            drawCircle(accent.copy(alpha = 0.06f), radius = size.minDimension * 0.44f, center = c, style = Stroke(1f))
            drawCircle(accent.copy(alpha = 0.035f), radius = size.minDimension * 0.72f, center = c, style = Stroke(0.8f))

            // Listening acoustic pulse wave
            if (isListening) {
                val waveT = (phase / (2f * PI.toFloat())) * 3f % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - waveT) * 0.28f),
                    radius = size.minDimension * (0.20f + waveT * 0.65f),
                    center = c,
                    style = Stroke(1.8f)
                )
            }

            // Sweeping subtle scan band
            val sy = scan * size.height
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, accent.copy(alpha = 0.038f), Color.Transparent),
                    startY = sy - 42f,
                    endY = sy + 42f
                ),
                topLeft = Offset(0f, sy - 42f),
                size = Size(size.width, 84f)
            )

            // Compute live positions of the mini-particle swarm
            val livePositions = ArrayList<Offset>(28)
            val pull = if (isActive) 0.08f * sin(phase * 2f) else 0f

            particles.forEachIndexed { idx, p ->
                val ang = p.baseAngle + phase * p.orbitSpeed
                val breathe = 1f + 0.07f * sin(phase * p.driftSpeed * 2f + p.phaseOffset) - pull
                val r = p.baseRadiusFrac * maxR * breathe
                val px = c.x + cos(ang) * r
                val py = c.y + sin(ang) * r * (if (isActive) 0.96f else 1.04f)
                if (px < -12f || px > size.width + 12f || py < -12f || py > size.height + 12f) return@forEachIndexed

                val twinkle = 0.55f + 0.45f * sin(phase * 3f + p.phaseOffset)
                val pColor = (if (p.isWhite) Color.White else accent).copy(alpha = (p.alpha * twinkle).coerceIn(0.05f, 0.88f))
                val pos = Offset(px, py)

                if (idx < 28) livePositions.add(pos)

                // Micro velocity trail along orbital tangent
                val trailLen = (if (isActive || isListening) 11f else 6.5f) * p.driftSpeed
                val tx = px + sin(ang) * trailLen * (if (p.orbitSpeed >= 0f) 1f else -1f)
                val ty = py - cos(ang) * trailLen * (if (p.orbitSpeed >= 0f) 1f else -1f)
                drawLine(
                    color = pColor.copy(alpha = pColor.alpha * 0.45f),
                    start = Offset(tx, ty),
                    end = pos,
                    strokeWidth = (p.sizePx * 0.58f).coerceAtLeast(0.7f),
                    cap = StrokeCap.Round
                )

                if (p.isSpark) {
                    // Tiny diamond/cross luminous spark fleck
                    val s = p.sizePx * 1.45f
                    drawLine(pColor, Offset(px - s, py), Offset(px + s, py), strokeWidth = 1f, cap = StrokeCap.Round)
                    drawLine(pColor, Offset(px, py - s), Offset(px, py + s), strokeWidth = 1f, cap = StrokeCap.Round)
                } else {
                    drawCircle(color = pColor, radius = p.sizePx, center = pos)
                }
            }

            // Ultra-faint neural constellation filaments between nearby particles
            val linkDist = if (isActive) 138f else 108f
            for (i in livePositions.indices) {
                val a = livePositions[i]
                for (j in i + 1 until livePositions.size) {
                    val b = livePositions[j]
                    val d = hypot(a.x - b.x, a.y - b.y)
                    if (d < linkDist) {
                        val fade = (1f - d / linkDist) * (if (isActive) 0.22f else 0.12f)
                        drawLine(accent.copy(alpha = fade), a, b, strokeWidth = 0.8f)
                    }
                }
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
    modifier: Modifier = Modifier,
    pulsing: Boolean = false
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
 * 4-layer volumetric Stark Arc Reactor orb with orbiting mini energy sparks & distinct core geometries.
 */
@Composable
fun AnimatedCoreOrb(
    coreAgent: CoreAgentId,
    state: AgentRuntimeState,
    modifier: Modifier = Modifier,
    glowIntensity: Float = 0.9f,
    speedMultiplier: Float = 1f
) {
    val primary = RoseColors.accentFor(coreAgent)
    val secondary = RoseColors.secondaryFor(coreAgent)
    val activeBoost = when (state) {
        AgentRuntimeState.EXECUTING -> 2.3f
        AgentRuntimeState.THINKING -> 1.7f
        AgentRuntimeState.ERROR -> 2.0f
        else -> 1f
    }
    val sparks = remember(coreAgent) {
        val rng = Random(coreAgent.ordinal * 997 + 17)
        List(26) {
            Triple(
                rng.nextFloat() * 360f,
                0.76f + rng.nextFloat() * 0.44f,
                (1.1f + rng.nextFloat() * 2.1f) * if (rng.nextBoolean()) 1f else -1f
            )
        }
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
        val r = size.minDimension * 0.42f

        // 1. Volumetric outer plasma bloom
        drawCircle(
            brush = Brush.radialGradient(
                listOf(primary.copy(alpha = 0.44f * glowIntensity), primary.copy(alpha = 0.14f * glowIntensity), Color.Transparent),
                center = c,
                radius = r * 1.50f * pulse
            ),
            radius = r * 1.50f * pulse,
            center = c
        )

        // 2. Orbiting mini energy spark swarm around the reactor
        sparks.forEachIndexed { idx, (startDeg, radMul, speedMul) ->
            val deg = (startDeg + spin * speedMul) * PI / 180.0
            val sr = r * radMul * (0.97f + 0.04f * sin(deg * 2.0).toFloat())
            val sx = c.x + cos(deg).toFloat() * sr
            val sy = c.y + sin(deg).toFloat() * sr
            val sc = if (idx % 3 == 0) Color.White else if (idx % 2 == 0) secondary else primary
            val sAlpha = (0.35f + 0.55f * ((sin(deg * 3.0) + 1.0) * 0.5)).toFloat()
            val tailDeg = deg - (0.14 * speedMul)
            drawLine(
                color = sc.copy(alpha = sAlpha * 0.45f),
                start = Offset(c.x + cos(tailDeg).toFloat() * sr, c.y + sin(tailDeg).toFloat() * sr),
                end = Offset(sx, sy),
                strokeWidth = 1.5f,
                cap = StrokeCap.Round
            )
            drawCircle(sc.copy(alpha = sAlpha), radius = if (idx % 5 == 0) 2.6f else 1.6f, center = Offset(sx, sy))
        }

        // 3. Outer calibrated hairline compass
        drawCircle(primary.copy(alpha = 0.22f), radius = r * 1.02f, center = c, style = Stroke(1f))

        // 4. Unique geometric turbine blades per core agent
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
                val ch = r * 1.08f
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x - ch, c.y), Offset(c.x - r * 0.65f, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x + r * 0.65f, c.y), Offset(c.x + ch, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y - ch), Offset(c.x, c.y - r * 0.65f), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y + r * 0.65f), Offset(c.x, c.y + ch), 1.8f)
            }
            CoreAgentId.ROSE -> {
                drawArc(primary.copy(alpha = 0.92f), startAngle = spin, sweepAngle = 155f, useCenter = false, style = Stroke(5.5f, cap = StrokeCap.Round))
                drawArc(secondary.copy(alpha = 0.72f), startAngle = -spin * 1.25f + 40f, sweepAngle = 128f, useCenter = false, style = Stroke(3.2f, cap = StrokeCap.Round))
                drawArc(primary.copy(alpha = 0.48f), startAngle = spin * 1.7f + 200f, sweepAngle = 90f, useCenter = false, style = Stroke(2.2f, cap = StrokeCap.Round))
            }
        }

        // 5. Precision orbital tick ring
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

        // 6. Incandescent plasma core
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f), secondary.copy(alpha = 0.8f), primary, primary.copy(alpha = 0.10f)),
                center = c,
                radius = r * 0.54f * pulse
            ),
            radius = r * 0.54f * pulse,
            center = c
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.45f),
            radius = r * 0.44f * pulse,
            center = c,
            style = Stroke(1f)
        )
    }
}
