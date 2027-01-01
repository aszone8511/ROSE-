package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.proactive.ProactiveSuggestion
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.launcher.InstalledApp
import com.rose.os.platform.storage.SecureKeyVault
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.VoiceWaveformBar
import com.rose.os.ui.theme.LocalReducedMotion
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeLauncherScreen(
    installedApps: List<InstalledApp>,
    appLauncher: AppLauncherRepository,
    vault: SecureKeyVault,
    activeCore: CoreAgentId,
    coreState: AgentRuntimeState,
    batteryPercent: Int,
    freeStorageGb: Double,
    activeAgentCount: Int,
    aiReadyCount: Int,
    isListening: Boolean,
    wakeServiceRunning: Boolean,
    rmsLevel: Float,
    voiceError: String?,
    proactiveHint: ProactiveSuggestion?,
    onLaunchApp: (InstalledApp) -> Unit,
    onVoiceTap: () -> Unit,
    onToggleWakeService: () -> Unit,
    onOpenLockOverlay: () -> Unit,
    onOpenAgentChat: () -> Unit,
    onOpenAiSetup: () -> Unit,
    onProactiveAction: (ProactiveSuggestion) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    var drawerExpanded by remember { mutableStateOf(false) }
    var fullGridMode by remember { mutableStateOf(false) }
    var showCustomizer by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var wheelPage by remember { mutableIntStateOf(0) }
    var wheelRotation by remember { mutableFloatStateOf(0f) }

    var ringScale by remember { mutableFloatStateOf(vault.getString("orb_scale", "1.0").toFloatOrNull() ?: 1f) }
    var glowIntensity by remember { mutableFloatStateOf(vault.getString("orb_glow", "0.95").toFloatOrNull() ?: 0.95f) }
    var spinSpeed by remember { mutableFloatStateOf(vault.getString("orb_speed", "1.0").toFloatOrNull() ?: 1f) }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
    var clockTime by remember { mutableStateOf(timeFmt.format(Date())) }
    var clockDate by remember { mutableStateOf(dateFmt.format(Date()).uppercase()) }

    val icons = remember { mutableStateMapOf<String, ImageBitmap>() }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            clockTime = timeFmt.format(now)
            clockDate = dateFmt.format(now).uppercase()
            delay(15_000)
        }
    }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter { it.label.contains(searchQuery, ignoreCase = true) }
    }

    val pageSize = 8
    val totalPages = ((filteredApps.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    val safePage = wheelPage.coerceIn(0, totalPages - 1)
    val ringApps = remember(filteredApps, safePage) {
        filteredApps.drop(safePage * pageSize).take(pageSize)
    }

    val neededPackages = remember(ringApps, fullGridMode, filteredApps) {
        if (fullGridMode) filteredApps.map { it.packageName } else ringApps.map { it.packageName }
    }
    LaunchedEffect(neededPackages) {
        withContext(Dispatchers.IO) {
            neededPackages.forEach { pkg ->
                if (!icons.containsKey(pkg)) {
                    val bmp = appLauncher.loadAppIcon(pkg, 96)
                    if (bmp != null) withContext(Dispatchers.Main) { icons[pkg] = bmp }
                }
            }
        }
    }

    val expansion by animateFloatAsState(
        targetValue = if (drawerExpanded) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else RoseMotion.spatialSpring(),
        label = "iris-bloom"
    )
    val orbPressedSource = remember { MutableInteractionSource() }
    val orbPressed by orbPressedSource.collectIsPressedAsState()
    val orbScale by animateFloatAsState(
        targetValue = if (orbPressed && !reducedMotion) 0.94f else 1f,
        animationSpec = RoseMotion.snappySpring(),
        label = "orb-press"
    )
    val accent = RoseColors.accentFor(activeCore)
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 84.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Obsidian Telemetry Header
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        clockTime,
                        color = RoseColors.TextPrimary,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp)
                    )
                    Text(
                        clockDate,
                        color = RoseColors.TextMuted,
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp)
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        LuminousBadge(
                            text = if (aiReadyCount > 0) "AI ONLINE" else "SETUP AI",
                            color = if (aiReadyCount > 0) RoseColors.Success else RoseColors.Warning,
                            modifier = Modifier.clickable { onOpenAiSetup() },
                            pulsing = aiReadyCount == 0
                        )
                        IconButton(
                            onClick = { showCustomizer = !showCustomizer },
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (showCustomizer) accent.copy(alpha = 0.22f) else RoseColors.Glass)
                                .border(0.85.dp, accent.copy(alpha = if (showCustomizer) 0.85f else 0.35f), CircleShape)
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Calibrate Orb", tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(RoseColors.Void.copy(alpha = 0.6f))
                            .border(0.7.dp, RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "BAT ${if (batteryPercent >= 0) "$batteryPercent%" else "--"}",
                            color = if (batteryPercent in 0..20) RoseColors.Warning else RoseColors.TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text("·", color = RoseColors.TextDim, style = MaterialTheme.typography.labelSmall)
                        Text(
                            "${"%.1f".format(freeStorageGb.coerceAtLeast(0.0))}G",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text("·", color = RoseColors.TextDim, style = MaterialTheme.typography.labelSmall)
                        Text(
                            "${installedApps.size} APPS",
                            color = accent.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            // Proactive Whisper Card
            if (proactiveHint != null && !drawerExpanded && !fullGridMode) {
                GlassCard(
                    accent = if (aiReadyCount == 0) RoseColors.Warning else accent,
                    cornerRadius = 15.dp,
                    modifier = Modifier.fillMaxWidth().clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onProactiveAction(proactiveHint)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background((if (aiReadyCount == 0) RoseColors.Warning else accent).copy(alpha = 0.18f))
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (aiReadyCount == 0) RoseColors.Warning else accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(proactiveHint.title, color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                            Text(
                                proactiveHint.detail,
                                color = RoseColors.TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        AnimatedVisibility(visible = showCustomizer) {
            GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("REACTOR CALIBRATION", color = accent, style = MaterialTheme.typography.labelMedium)
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close calibration",
                            tint = RoseColors.TextMuted,
                            modifier = Modifier.size(16.dp).clickable { showCustomizer = false }
                        )
                    }
                    CalSlider("Size", ringScale, 0.80f..1.12f, accent) { ringScale = it; vault.putString("orb_scale", it.toString()) }
                    CalSlider("Glow", glowIntensity, 0.45f..1.30f, accent) { glowIntensity = it; vault.putString("orb_glow", it.toString()) }
                    CalSlider("Spin", spinSpeed, 0.50f..2.20f, accent) { spinSpeed = it; vault.putString("orb_speed", it.toString()) }
                }
            }
        }

        if (fullGridMode) {
            GlassCard(accent = accent, showBrackets = true, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("APP DRAWER", color = accent, style = MaterialTheme.typography.labelMedium)
                            Text("${filteredApps.size} installed", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        RoseActionButton(
                            label = "Orb",
                            accent = accent,
                            icon = Icons.Rounded.Close,
                            variant = RoseButtonVariant.OUTLINE,
                            compact = true,
                            onClick = { fullGridMode = false }
                        )
                    }
                    RoseHudInput(
                        value = searchQuery,
                        onValueChange = { searchQuery = it; wheelPage = 0 },
                        placeholder = "Search installed apps...",
                        accent = accent,
                        leadingIcon = Icons.Rounded.Search,
                        showClear = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (filteredApps.isEmpty()) {
                        RoseEmptyState(
                            icon = Icons.Rounded.Apps,
                            title = "No apps matched",
                            subtitle = "Try a shorter app name or clear your search filter.",
                            accent = accent,
                            actionLabel = "Clear Search",
                            onAction = { searchQuery = "" }
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 74.dp),
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                AuraAppOrbIcon(app, icons[app.packageName], accent) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onLaunchApp(app)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(totalPages, drawerExpanded) {
                        if (!drawerExpanded) return@pointerInput
                        var accum = 0f
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (accum < -90f && safePage < totalPages - 1) {
                                    wheelPage++
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (accum > 90f && safePage > 0) {
                                    wheelPage--
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                wheelRotation = 0f
                                accum = 0f
                            },
                            onHorizontalDrag = { _, drag ->
                                accum += drag
                                wheelRotation = (accum * 0.003f).coerceIn(-0.6f, 0.6f)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val maxSide = minOf(maxWidth, maxHeight)
                val orbSize = (maxSide * (if (drawerExpanded) 0.38f else 0.60f) * ringScale).coerceIn(124.dp, 260.dp)
                val ringRadiusDp = (maxSide * 0.36f).coerceIn(106.dp, 178.dp)
                val ringRadiusPx = with(density) { (ringRadiusDp * expansion).toPx() }

                // Calibrated orbital guide track behind radial apps
                if (expansion > 0.05f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            color = accent.copy(alpha = 0.16f * expansion),
                            radius = ringRadiusPx,
                            center = c,
                            style = Stroke(1.2f)
                        )
                        for (i in 0 until 24) {
                            val rad = (i * 15f) * PI / 180.0 + wheelRotation
                            val r0 = ringRadiusPx - if (i % 3 == 0) 8f else 4f
                            val r1 = ringRadiusPx + if (i % 3 == 0) 8f else 4f
                            drawLine(
                                color = accent.copy(alpha = (if (i % 3 == 0) 0.42f else 0.16f) * expansion),
                                start = Offset(c.x + cos(rad).toFloat() * r0, c.y + sin(rad).toFloat() * r0),
                                end = Offset(c.x + cos(rad).toFloat() * r1, c.y + sin(rad).toFloat() * r1),
                                strokeWidth = if (i % 3 == 0) 1.6f else 0.9f
                            )
                        }
                    }

                    ringApps.forEachIndexed { idx, app ->
                        val angle = (idx * 2.0 * PI / ringApps.size.coerceAtLeast(1)) - PI / 2.0 + wheelRotation
                        val ox = (cos(angle) * ringRadiusPx).roundToInt()
                        val oy = (sin(angle) * ringRadiusPx).roundToInt()
                        val iconScale = (0.52f + 0.48f * expansion).coerceIn(0f, 1.05f)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(ox, oy) }
                                .graphicsLayer {
                                    alpha = expansion.coerceIn(0f, 1f)
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                        ) {
                            AuraAppOrbIcon(app, icons[app.packageName], accent) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onLaunchApp(app)
                            }
                        }
                    }
                }

                // Central Arc Reactor: Tap = bloom apps, Long-press = instant voice
                Box(
                    modifier = Modifier
                        .size(orbSize)
                        .graphicsLayer {
                            scaleX = orbScale
                            scaleY = orbScale
                        }
                        .clip(CircleShape)
                        .combinedClickable(
                            interactionSource = orbPressedSource,
                            indication = null,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                drawerExpanded = !drawerExpanded
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onVoiceTap()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedCoreOrb(
                        coreAgent = activeCore,
                        state = if (isListening || wakeServiceRunning) AgentRuntimeState.EXECUTING else coreState,
                        modifier = Modifier.fillMaxSize(),
                        glowIntensity = glowIntensity,
                        speedMultiplier = spinSpeed
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            activeCore.name,
                            color = Color.White,
                            fontSize = if (drawerExpanded) 16.sp else 25.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 6.sp
                        )
                        Text(
                            when {
                                isListening -> "LISTENING"
                                wakeServiceRunning -> "WAKE READY"
                                drawerExpanded -> "RING ${safePage + 1}/$totalPages"
                                activeAgentCount > 0 -> "$activeAgentCount ACTIVE"
                                else -> "TAP / HOLD"
                            },
                            color = accent,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.6.sp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(visible = isListening) {
                VoiceWaveformBar(rmsLevel = rmsLevel, accent = accent)
            }
            if (!voiceError.isNullOrBlank()) {
                Text(voiceError, color = RoseColors.Warning, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            AnimatedVisibility(visible = drawerExpanded && !fullGridMode, enter = fadeIn(), exit = fadeOut()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = safePage > 0, onClick = { wheelPage = (safePage - 1).coerceAtLeast(0) }) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev ring", tint = if (safePage > 0) accent else RoseColors.TextDim)
                    }
                    Text(
                        "SWIPE OR TAP · ${safePage + 1}/$totalPages",
                        color = RoseColors.TextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    IconButton(enabled = safePage < totalPages - 1, onClick = { wheelPage = (safePage + 1).coerceAtMost(totalPages - 1) }) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next ring", tint = if (safePage < totalPages - 1) accent else RoseColors.TextDim)
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoseActionButton(
                    label = if (wakeServiceRunning) "Wake ON" else "Wake",
                    accent = if (wakeServiceRunning) RoseColors.Success else RoseColors.FridayCyan,
                    icon = Icons.Rounded.Hearing,
                    variant = if (wakeServiceRunning) RoseButtonVariant.PRIMARY else RoseButtonVariant.TONAL,
                    compact = true,
                    onClick = onToggleWakeService
                )
                RoseActionButton(
                    label = if (isListening) "Listening" else "Speak",
                    accent = RoseColors.RosePrimary,
                    icon = Icons.Rounded.Mic,
                    variant = if (isListening) RoseButtonVariant.PRIMARY else RoseButtonVariant.TONAL,
                    compact = true,
                    onClick = onVoiceTap
                )
                RoseActionButton(
                    label = if (drawerExpanded) "All" else "Apps",
                    accent = RoseColors.JarvisGold,
                    icon = if (drawerExpanded) Icons.Rounded.GridView else Icons.Rounded.Apps,
                    variant = RoseButtonVariant.TONAL,
                    compact = true,
                    onClick = { if (drawerExpanded) fullGridMode = true else drawerExpanded = true }
                )
                RoseActionButton(
                    label = "Lock",
                    accent = RoseColors.UltronCrimson,
                    icon = Icons.Rounded.Lock,
                    variant = RoseButtonVariant.DANGER,
                    compact = true,
                    onClick = onOpenLockOverlay
                )
            }
            Text(
                if (wakeServiceRunning) "Say \"Hey Jarvis\", \"Friday\", \"Ultron\", or \"Rose\" in any app"
                else "Tap orb for apps · Hold orb to speak · Wake for hands-free",
                color = RoseColors.TextMuted,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable { if (aiReadyCount == 0) onOpenAiSetup() else onOpenAgentChat() }
            )
        }
    }
}

@Composable
private fun CalSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, accent: Color, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = RoseColors.TextMuted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(42.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = RoseColors.Surface3
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            "${"%.2f".format(value)}",
            color = RoseColors.TextPrimary,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(34.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun AuraAppOrbIcon(app: InstalledApp, icon: ImageBitmap?, accent: Color, onClick: () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.90f else 1f,
        animationSpec = RoseMotion.snappySpring(),
        label = "app-press"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(70.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .padding(vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(RoseColors.Surface1.copy(alpha = 0.92f))
                .border(0.9.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Image(bitmap = icon, contentDescription = app.label, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
            } else {
                Text(app.label.take(2).uppercase(), color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            app.label,
            color = RoseColors.TextPrimary,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
