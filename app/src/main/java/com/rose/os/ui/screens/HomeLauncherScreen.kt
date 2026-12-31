package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.VoiceWaveformBar
import com.rose.os.ui.theme.RoseColors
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
        if (fullGridMode) filteredApps.take(56).map { it.packageName } else ringApps.map { it.packageName }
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
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 200f),
        label = "iris-bloom"
    )
    val accent = RoseColors.accentFor(activeCore)
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 80.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimal Stark telemetry header
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        clockTime,
                        color = RoseColors.TextPrimary,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Thin,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 3.sp
                    )
                    Text(clockDate, color = RoseColors.TextMuted, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(RoseColors.Glass)
                                .border(0.8.dp, accent.copy(alpha = 0.35f), CircleShape)
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Calibrate Orb", tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        "BAT ${if (batteryPercent >= 0) "$batteryPercent%" else "--"} · ${"%.1f".format(freeStorageGb.coerceAtLeast(0.0))}G · 100 NODES",
                        color = RoseColors.TextMuted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp
                    )
                }
            }

            // Proactive Whisper Pill
            if (proactiveHint != null && !drawerExpanded && !fullGridMode) {
                GlassCard(
                    accent = if (aiReadyCount == 0) RoseColors.Warning else accent,
                    cornerRadius = 14.dp,
                    modifier = Modifier.fillMaxWidth().clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onProactiveAction(proactiveHint)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(proactiveHint.title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text(proactiveHint.detail, color = RoseColors.TextMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("→", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        AnimatedVisibility(visible = showCustomizer) {
            GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("REACTOR CALIBRATION", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                    CalSlider("Size", ringScale, 0.80f..1.12f, accent) { ringScale = it; vault.putString("orb_scale", it.toString()) }
                    CalSlider("Glow", glowIntensity, 0.45f..1.30f, accent) { glowIntensity = it; vault.putString("orb_glow", it.toString()) }
                    CalSlider("Spin", spinSpeed, 0.50f..2.20f, accent) { spinSpeed = it; vault.putString("orb_speed", it.toString()) }
                }
            }
        }

        if (fullGridMode) {
            GlassCard(accent = accent, showBrackets = true, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("APPLICATIONS (${filteredApps.size})", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Text("Close", color = RoseColors.TextMuted, fontSize = 11.sp, modifier = Modifier.clickable { fullGridMode = false }.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                    RoseHudInput(searchQuery, { searchQuery = it; wheelPage = 0 }, "Search installed apps...", accent, Modifier.fillMaxWidth())
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                val orbSize = (maxSide * (if (drawerExpanded) 0.40f else 0.62f) * ringScale).coerceIn(124.dp, 248.dp)
                val ringRadiusDp = (maxSide * 0.37f).coerceIn(106.dp, 150.dp)
                val ringRadiusPx = with(density) { (ringRadiusDp * expansion).toPx() }

                if (expansion > 0.06f) {
                    ringApps.forEachIndexed { idx, app ->
                        val angle = (idx * 2.0 * PI / ringApps.size.coerceAtLeast(1)) - PI / 2.0 + wheelRotation
                        val ox = (cos(angle) * ringRadiusPx).roundToInt()
                        val oy = (sin(angle) * ringRadiusPx).roundToInt()
                        Box(modifier = Modifier.offset { IntOffset(ox, oy) }) {
                            AuraAppOrbIcon(app, icons[app.packageName], accent) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onLaunchApp(app)
                            }
                        }
                    }
                }

                // Central Reactor: Tap = bloom apps, Long-press = instant voice!
                Box(
                    modifier = Modifier
                        .size(orbSize)
                        .clip(CircleShape)
                        .combinedClickable(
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
                            fontSize = if (drawerExpanded) 16.sp else 24.sp,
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
                            fontSize = 8.5.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.6.sp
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
                Text(voiceError, color = RoseColors.Warning, fontSize = 11.sp, textAlign = TextAlign.Center)
            }
            AnimatedVisibility(visible = drawerExpanded && !fullGridMode, enter = fadeIn(), exit = fadeOut()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = safePage > 0, onClick = { wheelPage = (safePage - 1).coerceAtLeast(0) }) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev ring", tint = accent)
                    }
                    Text("SPIN OR SWIPE · ${installedApps.size} APPS", color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    IconButton(enabled = safePage < totalPages - 1, onClick = { wheelPage = (safePage + 1).coerceAtMost(totalPages - 1) }) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next ring", tint = accent)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                AuraPillBtn(
                    Icons.Rounded.Hearing,
                    if (wakeServiceRunning) "Wake ON" else "Wake",
                    if (wakeServiceRunning) RoseColors.Success else RoseColors.FridayCyan
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleWakeService()
                }
                AuraPillBtn(Icons.Rounded.Mic, if (isListening) "Listening" else "Speak", RoseColors.RosePrimary, onVoiceTap)
                AuraPillBtn(
                    if (drawerExpanded) Icons.Rounded.GridView else Icons.Rounded.Apps,
                    if (drawerExpanded) "All" else "Apps",
                    RoseColors.JarvisGold
                ) { if (drawerExpanded) fullGridMode = true else drawerExpanded = true }
                AuraPillBtn(Icons.Rounded.Lock, "Lock", RoseColors.UltronCrimson, onOpenLockOverlay)
            }
            Text(
                if (wakeServiceRunning) "Say \"Hey Jarvis\", \"Friday\", \"Ultron\", or \"Rose\" in any app"
                else "Hold orb to speak · Tap Wake for hands-free across all apps",
                color = RoseColors.TextMuted,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable { if (aiReadyCount == 0) onOpenAiSetup() else onOpenAgentChat() }
            )
        }
    }
}

@Composable
private fun CalSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, accent: Color, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = RoseColors.TextMuted, fontSize = 10.sp, modifier = Modifier.width(38.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AuraAppOrbIcon(app: InstalledApp, icon: ImageBitmap?, accent: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Color(0xE00A1122))
                .border(0.9.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Image(bitmap = icon, contentDescription = app.label, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
            } else {
                Text(app.label.take(2).uppercase(), color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            app.label,
            color = RoseColors.TextPrimary,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AuraPillBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xE0091020))
            .border(0.9.dp, color.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(15.dp))
        Text(label, color = RoseColors.TextPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}
