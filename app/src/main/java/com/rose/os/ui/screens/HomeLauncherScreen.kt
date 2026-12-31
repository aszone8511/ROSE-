package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.launcher.InstalledApp
import com.rose.os.platform.storage.SecureKeyVault
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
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
    isListening: Boolean,
    rmsLevel: Float,
    voiceError: String?,
    onLaunchApp: (InstalledApp) -> Unit,
    onVoiceTap: () -> Unit,
    onOpenLockOverlay: () -> Unit,
    onOpenAgentChat: () -> Unit,
    onOpenWorld: () -> Unit
) {
    var drawerExpanded by remember { mutableStateOf(false) }
    var fullGridMode by remember { mutableStateOf(false) }
    var showCustomizer by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var wheelPage by remember { mutableIntStateOf(0) }

    var ringScale by remember { mutableFloatStateOf(vault.getString("orb_scale", "1.0").toFloatOrNull() ?: 1f) }
    var glowIntensity by remember { mutableFloatStateOf(vault.getString("orb_glow", "0.9").toFloatOrNull() ?: 0.9f) }
    var spinSpeed by remember { mutableFloatStateOf(vault.getString("orb_speed", "1.0").toFloatOrNull() ?: 1f) }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
    var clockTime by remember { mutableStateOf(timeFmt.format(Date())) }
    var clockDate by remember { mutableStateOf(dateFmt.format(Date()).uppercase()) }

    val icons = remember { mutableStateMapOf<String, ImageBitmap>() }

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
        val start = safePage * pageSize
        filteredApps.drop(start).take(pageSize)
    }

    // Load real Android app icons asynchronously on background IO thread (zero lag!)
    val neededPackages = remember(ringApps, fullGridMode, filteredApps) {
        if (fullGridMode) filteredApps.take(48).map { it.packageName } else ringApps.map { it.packageName }
    }
    LaunchedEffect(neededPackages) {
        withContext(Dispatchers.IO) {
            neededPackages.forEach { pkg ->
                if (!icons.containsKey(pkg)) {
                    val bmp = appLauncher.loadAppIcon(pkg, 96)
                    if (bmp != null) {
                        withContext(Dispatchers.Main) {
                            icons[pkg] = bmp
                        }
                    }
                }
            }
        }
    }

    val expansion by animateFloatAsState(
        targetValue = if (drawerExpanded) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 220f),
        label = "drawer-expand"
    )
    val accent = RoseColors.accentFor(activeCore)
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 76.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimal top telemetry strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    clockTime,
                    color = RoseColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp
                )
                Text(clockDate, color = RoseColors.TextMuted, fontSize = 11.sp, letterSpacing = 1.6.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassCard(accent = accent, cornerRadius = 14.dp) {
                    Text(
                        text = "${if (batteryPercent >= 0) "$batteryPercent%" else "--"} • ${"%.1f".format(freeStorageGb.coerceAtLeast(0.0))}G",
                        color = RoseColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                IconButton(
                    onClick = { showCustomizer = !showCustomizer },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(RoseColors.Glass)
                        .border(1.dp, accent.copy(alpha = 0.3f), CircleShape)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Customize Orb", tint = accent, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Optional Orb Customizer
        AnimatedVisibility(visible = showCustomizer) {
            GlassCard(accent = accent, showBrackets = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("ORB CALIBRATION", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Size", color = RoseColors.TextMuted, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                        Slider(
                            value = ringScale,
                            onValueChange = {
                                ringScale = it
                                vault.putString("orb_scale", it.toString())
                            },
                            valueRange = 0.80f..1.12f,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Glow", color = RoseColors.TextMuted, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                        Slider(
                            value = glowIntensity,
                            onValueChange = {
                                glowIntensity = it
                                vault.putString("orb_glow", it.toString())
                            },
                            valueRange = 0.40f..1.25f,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Spin", color = RoseColors.TextMuted, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                        Slider(
                            value = spinSpeed,
                            onValueChange = {
                                spinSpeed = it
                                vault.putString("orb_speed", it.toString())
                            },
                            valueRange = 0.50f..2.20f,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Main Center Area: Responsive non-overlapping orbital drawer OR full app grid
        if (fullGridMode) {
            GlassCard(accent = accent, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp)) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("ALL APPS (${filteredApps.size})", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text(
                            "Close",
                            color = RoseColors.TextMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { fullGridMode = false }.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    RoseHudInput(
                        value = searchQuery,
                        onValueChange = { searchQuery = it; wheelPage = 0 },
                        placeholder = "Search installed apps...",
                        accent = accent,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            AppBadgeNode(app = app, icon = icons[app.packageName], accent = accent) {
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
                                if (accum < -60f && safePage < totalPages - 1) wheelPage++
                                else if (accum > 60f && safePage > 0) wheelPage--
                                accum = 0f
                            },
                            onHorizontalDrag = { _, dragAmount -> accum += dragAmount }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val maxSide = minOf(maxWidth, maxHeight)
                val orbSize = (maxSide * (if (drawerExpanded) 0.42f else 0.56f) * ringScale).coerceIn(124.dp, 224.dp)
                val ringRadiusDp = (maxSide * 0.37f).coerceIn(106.dp, 146.dp)
                val ringRadiusPx = with(density) { (ringRadiusDp * expansion).toPx() }

                // Expanding orbital wheel of REAL Android app icons
                if (expansion > 0.08f) {
                    ringApps.forEachIndexed { idx, app ->
                        val angle = (idx * 2.0 * PI / ringApps.size.coerceAtLeast(1)) - PI / 2.0
                        val ox = (cos(angle) * ringRadiusPx).roundToInt()
                        val oy = (sin(angle) * ringRadiusPx).roundToInt()
                        Box(modifier = Modifier.offset { IntOffset(ox, oy) }) {
                            AppBadgeNode(app = app, icon = icons[app.packageName], accent = accent) {
                                onLaunchApp(app)
                            }
                        }
                    }
                }

                // Central interactive arc-reactor orb
                Box(
                    modifier = Modifier
                        .size(orbSize)
                        .clip(CircleShape)
                        .clickable { drawerExpanded = !drawerExpanded },
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedCoreOrb(
                        coreAgent = activeCore,
                        state = if (isListening) AgentRuntimeState.EXECUTING else coreState,
                        glowIntensity = glowIntensity,
                        speedMultiplier = spinSpeed,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            activeCore.name,
                            color = Color.White,
                            fontSize = if (drawerExpanded) 16.sp else 21.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 5.sp
                        )
                        Text(
                            when {
                                isListening -> "LISTENING"
                                drawerExpanded -> "RING ${safePage + 1}/$totalPages"
                                activeAgentCount > 0 -> "$activeAgentCount ACTIVE"
                                else -> "TAP FOR APPS"
                            },
                            color = accent,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.4.sp
                        )
                    }
                }
            }
        }

        // Bottom minimal voice/app control strip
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

            // Ring pagination when expanded
            AnimatedVisibility(visible = drawerExpanded && !fullGridMode, enter = fadeIn(), exit = fadeOut()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = safePage > 0,
                        onClick = { wheelPage = (safePage - 1).coerceAtLeast(0) }
                    ) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev ring", tint = accent) }
                    Text(
                        "Swipe wheel • ${installedApps.size} apps",
                        color = RoseColors.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    IconButton(
                        enabled = safePage < totalPages - 1,
                        onClick = { wheelPage = (safePage + 1).coerceAtMost(totalPages - 1) }
                    ) { Icon(Icons.Rounded.ChevronRight, contentDescription = "Next ring", tint = accent) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                MiniActionPill(
                    icon = Icons.Rounded.Mic,
                    label = if (isListening) "Listening" else "Speak",
                    color = RoseColors.RosePrimary,
                    onClick = onVoiceTap
                )
                MiniActionPill(
                    icon = if (drawerExpanded) Icons.Rounded.GridView else Icons.Rounded.Apps,
                    label = if (drawerExpanded) "All Apps" else "Orb Apps",
                    color = RoseColors.FridayCyan,
                    onClick = {
                        if (drawerExpanded) fullGridMode = true else drawerExpanded = true
                    }
                )
                MiniActionPill(
                    icon = Icons.Rounded.Lock,
                    label = "Lock UI",
                    color = RoseColors.UltronCrimson,
                    onClick = onOpenLockOverlay
                )
            }

            Text(
                "Tap here to chat or explore the 100-agent world",
                color = RoseColors.TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.clickable { onOpenAgentChat() }
                    .padding(vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun AppBadgeNode(
    app: InstalledApp,
    icon: ImageBitmap?,
    accent: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xD90E1629))
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Image(bitmap = icon, contentDescription = app.label, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)))
            } else {
                Text(
                    app.label.take(2).uppercase(),
                    color = accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            app.label,
            color = RoseColors.TextPrimary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MiniActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xCC0C1426))
            .border(1.dp, color.copy(alpha = 0.42f), RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(16.dp))
        Text(label, color = RoseColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
