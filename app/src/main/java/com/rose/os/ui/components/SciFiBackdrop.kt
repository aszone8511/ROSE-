package com.rose.os.ui.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.rose.os.ui.theme.LocalReducedMotion
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseMotion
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
 * Obsidian Nebula kinetic mini-particle field: 96 orbital micro-particles with velocity trails,
 * diamond sparks, constellation filaments, and pre-allocated buffers for zero per-frame GC churn.
 * Automatically switches to serene static geometry when system reduced motion is enabled.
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
    val reducedMotion = LocalReducedMotion.current
    val particles = remember {
        val rng = Random(8080)
        List(96) { idx ->
            MiniParticle(
                baseAngle = rng.nextFloat() * (2f * PI.toFloat()),
                baseRadiusFrac = 0.08f + rng.nextFloat() * 0.92f,
                driftSpeed = 0.35f + rng.nextFloat() * 0.9f,
                orbitSpeed = (if (rng.nextBoolean()) 1f else -1f) * (0.18f + rng.nextFloat() * 0.65f),
                sizePx = if (idx % 7 == 0) 2.6f + rng.nextFloat() * 1.4f else 1.0f + rng.nextFloat() * 1.5f,
                alpha = 0.14f + rng.nextFloat() * 0.54f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                isSpark = idx % 11 == 0,
                isWhite = rng.nextFloat() > 0.62f
            )
        }
    }
    // Pre-allocated buffers avoid per-frame ArrayList/Offset GC allocations inside Canvas
    val linkX = remember { FloatArray(28) }
    val linkY = remember { FloatArray(28) }

    val effectiveSpeed = (speedMultiplier * when {
        isListening -> 1.75f
        isActive -> 1.48f
        else -> 1f
    }).coerceAtLeast(0.4f)

    val phase: Float
    val scan: Float
    if (reducedMotion) {
        phase = 0.9f
        scan = 0.35f
    } else {
        val transition = rememberInfiniteTransition(label = "nova-particles")
        val animPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI.toFloat()),
            animationSpec = infiniteRepeatable(
                tween(durationMillis = (28000 / effectiveSpeed).toInt(), easing = LinearEasing),
                RepeatMode.Restart
            ),
            label = "p-phase"
        )
        val animScan by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "scanline"
        )
        phase = animPhase
        scan = animScan
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isActive || isListening) 0.22f else 0.15f),
                        Color(0xFF050A15),
                        RoseColors.Void
                    ),
                    radius = 1480f
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * 0.42f)
            val maxR = hypot(size.width, size.height) * 0.56f

            // Ambient lower horizon bloom
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(accent.copy(alpha = if (isListening) 0.13f else 0.075f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.95f),
                    radius = size.width * 0.88f
                ),
                radius = size.width * 0.88f,
                center = Offset(size.width * 0.5f, size.height * 0.95f)
            )

            // Precision engraved astrolabe rings
            drawCircle(accent.copy(alpha = 0.055f), radius = size.minDimension * 0.44f, center = c, style = Stroke(1f))
            drawCircle(Color.White.copy(alpha = 0.025f), radius = size.minDimension * 0.72f, center = c, style = Stroke(0.8f))

            if (isListening && !reducedMotion) {
                val waveT = (phase / (2f * PI.toFloat())) * 3f % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - waveT) * 0.28f),
                    radius = size.minDimension * (0.20f + waveT * 0.65f),
                    center = c,
                    style = Stroke(1.8f)
                )
            }

            if (!reducedMotion) {
                val sy = scan * size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, accent.copy(alpha = 0.032f), Color.Transparent),
                        startY = sy - 42f,
                        endY = sy + 42f
                    ),
                    topLeft = Offset(0f, sy - 42f),
                    size = Size(size.width, 84f)
                )
            }

            var linkCount = 0
            val pull = if (isActive && !reducedMotion) 0.07f * sin(phase * 2f) else 0f

            for (idx in particles.indices) {
                val p = particles[idx]
                val ang = p.baseAngle + phase * p.orbitSpeed
                val breathe = 1f + 0.065f * sin(phase * p.driftSpeed * 2f + p.phaseOffset) - pull
                val r = p.baseRadiusFrac * maxR * breathe
                val px = c.x + cos(ang) * r
                val py = c.y + sin(ang) * r * (if (isActive) 0.96f else 1.04f)
                if (px < -12f || px > size.width + 12f || py < -12f || py > size.height + 12f) continue

                val twinkle = 0.56f + 0.44f * sin(phase * 3f + p.phaseOffset)
                val pColor = (if (p.isWhite) Color.White else accent).copy(alpha = (p.alpha * twinkle).coerceIn(0.05f, 0.85f))

                if (idx < linkX.size && linkCount < linkX.size) {
                    linkX[linkCount] = px
                    linkY[linkCount] = py
                    linkCount++
                }

                if (!reducedMotion) {
                    val trailLen = (if (isActive || isListening) 10.5f else 6f) * p.driftSpeed
                    val dir = if (p.orbitSpeed >= 0f) 1f else -1f
                    drawLine(
                        color = pColor.copy(alpha = pColor.alpha * 0.42f),
                        start = Offset(px + sin(ang) * trailLen * dir, py - cos(ang) * trailLen * dir),
                        end = Offset(px, py),
                        strokeWidth = (p.sizePx * 0.55f).coerceAtLeast(0.7f),
                        cap = StrokeCap.Round
                    )
                }

                if (p.isSpark) {
                    val s = p.sizePx * 1.45f
                    drawLine(pColor, Offset(px - s, py), Offset(px + s, py), strokeWidth = 1f, cap = StrokeCap.Round)
                    drawLine(pColor, Offset(px, py - s), Offset(px, py + s), strokeWidth = 1f, cap = StrokeCap.Round)
                } else {
                    drawCircle(color = pColor, radius = p.sizePx, center = Offset(px, py))
                }
            }

            val linkDist = if (isActive) 136f else 106f
            for (i in 0 until linkCount) {
                val ax = linkX[i]
                val ay = linkY[i]
                for (j in i + 1 until linkCount) {
                    val d = hypot(ax - linkX[j], ay - linkY[j])
                    if (d < linkDist) {
                        val fade = (1f - d / linkDist) * (if (isActive) 0.21f else 0.11f)
                        drawLine(accent.copy(alpha = fade), Offset(ax, ay), Offset(linkX[j], linkY[j]), strokeWidth = 0.75f)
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
                    colors = listOf(Color(0xE60D1528), Color(0xD4070C18))
                )
            )
            .border(
                width = 0.8.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.48f),
                        Color.White.copy(alpha = 0.08f),
                        accent.copy(alpha = 0.20f)
                    )
                ),
                shape = shape
            )
            .drawBehind {
                // Soft top specular glass reflection
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.055f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.28f
                    )
                )
                if (showBrackets) {
                    val len = 13.dp.toPx()
                    val st = 1.6.dp.toPx()
                    val c = accent.copy(alpha = 0.88f)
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
    val reducedMotion = LocalReducedMotion.current
    val alpha = if (pulsing && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "led")
        val a by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(920), RepeatMode.Reverse),
            label = "led-alpha"
        )
        a
    } else 1f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.48f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 3.5.dp)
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
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.85.sp
            ),
            maxLines = 1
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
    singleLine: Boolean = true,
    leadingIcon: ImageVector? = null,
    showClear: Boolean = false
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused) accent.copy(alpha = 0.92f) else accent.copy(alpha = 0.34f),
        animationSpec = tween(if (reducedMotion) 0 else RoseMotion.FastMs),
        label = "input-focus"
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) Color(0xEC070E1E) else Color(0xD9050912),
        animationSpec = tween(if (reducedMotion) 0 else RoseMotion.FastMs),
        label = "input-bg"
    )
    val shape = RoundedCornerShape(15.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(if (focused) 1.15.dp else 0.85.dp, borderColor, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (focused) accent else RoseColors.TextMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    color = RoseColors.TextMuted.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                interactionSource = interactionSource,
                textStyle = TextStyle(color = RoseColors.TextPrimary, fontSize = 13.sp, lineHeight = 18.sp),
                cursorBrush = SolidColor(accent),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (showClear && value.isNotEmpty()) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Clear",
                tint = RoseColors.TextMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable { onValueChange("") }
            )
        }
    }
}

@Composable
fun StreamingTypewriterText(
    fullText: String,
    animate: Boolean,
    color: Color = RoseColors.TextPrimary,
    fontSizeSp: Float = 13f
) {
    val reducedMotion = LocalReducedMotion.current
    val shouldAnimate = animate && !reducedMotion
    var visibleChars by remember(fullText, shouldAnimate) {
        mutableIntStateOf(if (shouldAnimate) 0 else fullText.length)
    }
    LaunchedEffect(fullText, shouldAnimate) {
        if (!shouldAnimate) {
            visibleChars = fullText.length
            return@LaunchedEffect
        }
        val step = (fullText.length / 44).coerceAtLeast(3)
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
    val reducedMotion = LocalReducedMotion.current
    val phase = if (reducedMotion) 1.2f else {
        val transition = rememberInfiniteTransition(label = "wave")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart),
            label = "wave-phase"
        )
        p
    }
    Row(
        modifier = modifier.height(30.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 13) {
            val envelope = 1f - kotlin.math.abs(i - 6) / 7f
            val wave = ((sin(phase + i * 0.65f) + 1f) / 2f).coerceIn(0.18f, 1f)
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
 * 4-layer volumetric Arc Reactor orb with orbiting sparks & unique core geometries.
 * Gracefully settles into a static precision emblem when reduced motion is enabled.
 */
@Composable
fun AnimatedCoreOrb(
    coreAgent: CoreAgentId,
    state: AgentRuntimeState,
    modifier: Modifier = Modifier,
    glowIntensity: Float = 0.9f,
    speedMultiplier: Float = 1f
) {
    val reducedMotion = LocalReducedMotion.current
    val primary = RoseColors.accentFor(coreAgent)
    val secondary = RoseColors.secondaryFor(coreAgent)
    val activeBoost = when (state) {
        AgentRuntimeState.EXECUTING -> 2.25f
        AgentRuntimeState.THINKING -> 1.65f
        AgentRuntimeState.ERROR -> 1.95f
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
    val spin: Float
    val pulse: Float
    if (reducedMotion) {
        spin = 24f
        pulse = 1f
    } else {
        val transition = rememberInfiniteTransition(label = "reactor")
        val s by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = (11500 / (speedMultiplier * activeBoost).coerceAtLeast(0.4f)).toInt(), easing = LinearEasing),
                RepeatMode.Restart
            ),
            label = "spin"
        )
        val p by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = (2400 / activeBoost).toInt()),
                RepeatMode.Reverse
            ),
            label = "pulse"
        )
        spin = s
        pulse = p
    }

    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.42f

        // 1. Volumetric outer plasma bloom
        drawCircle(
            brush = Brush.radialGradient(
                listOf(primary.copy(alpha = 0.42f * glowIntensity), primary.copy(alpha = 0.13f * glowIntensity), Color.Transparent),
                center = c,
                radius = r * 1.48f * pulse
            ),
            radius = r * 1.48f * pulse,
            center = c
        )

        // 2. Orbiting mini energy spark swarm
        sparks.forEachIndexed { idx, (startDeg, radMul, speedMul) ->
            val deg = (startDeg + spin * speedMul) * PI / 180.0
            val sr = r * radMul * (0.97f + 0.04f * sin(deg * 2.0).toFloat())
            val sx = c.x + cos(deg).toFloat() * sr
            val sy = c.y + sin(deg).toFloat() * sr
            val sc = if (idx % 3 == 0) Color.White else if (idx % 2 == 0) secondary else primary
            val sAlpha = (0.35f + 0.55f * ((sin(deg * 3.0) + 1.0) * 0.5)).toFloat()
            if (!reducedMotion) {
                val tailDeg = deg - (0.14 * speedMul)
                drawLine(
                    color = sc.copy(alpha = sAlpha * 0.45f),
                    start = Offset(c.x + cos(tailDeg).toFloat() * sr, c.y + sin(tailDeg).toFloat() * sr),
                    end = Offset(sx, sy),
                    strokeWidth = 1.45f,
                    cap = StrokeCap.Round
                )
            }
            drawCircle(sc.copy(alpha = sAlpha), radius = if (idx % 5 == 0) 2.5f else 1.5f, center = Offset(sx, sy))
        }

        // 3. Outer calibrated compass
        drawCircle(primary.copy(alpha = 0.24f), radius = r * 1.02f, center = c, style = Stroke(1f))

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
                    drawArc(primary, startAngle = spin + i * 90f, sweepAngle = 42f, useCenter = false, style = Stroke(4.8f))
                }
            }
            CoreAgentId.JARVIS -> {
                for (i in 0 until 3) {
                    drawArc(primary.copy(alpha = 0.9f), startAngle = spin + i * 120f, sweepAngle = 82f, useCenter = false, style = Stroke(4.6f, cap = StrokeCap.Round))
                }
                for (i in 0 until 6) {
                    drawArc(secondary.copy(alpha = 0.72f), startAngle = -spin * 1.4f + i * 60f, sweepAngle = 32f, useCenter = false, style = Stroke(2.8f))
                }
            }
            CoreAgentId.FRIDAY -> {
                for (i in 0 until 2) {
                    drawArc(primary.copy(alpha = 0.95f), startAngle = spin + i * 180f, sweepAngle = 115f, useCenter = false, style = Stroke(4.8f, cap = StrokeCap.Round))
                }
                val ch = r * 1.08f
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x - ch, c.y), Offset(c.x - r * 0.65f, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x + r * 0.65f, c.y), Offset(c.x + ch, c.y), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y - ch), Offset(c.x, c.y - r * 0.65f), 1.8f)
                drawLine(secondary.copy(alpha = 0.45f), Offset(c.x, c.y + r * 0.65f), Offset(c.x, c.y + ch), 1.8f)
            }
            CoreAgentId.ROSE -> {
                drawArc(primary.copy(alpha = 0.92f), startAngle = spin, sweepAngle = 155f, useCenter = false, style = Stroke(5.2f, cap = StrokeCap.Round))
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
                strokeWidth = if (i % 6 == 0) 2.2f else 1.1f
            )
        }

        // 6. Incandescent plasma core
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f), secondary.copy(alpha = 0.82f), primary, primary.copy(alpha = 0.10f)),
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
