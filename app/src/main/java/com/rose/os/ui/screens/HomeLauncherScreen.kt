package com.rose.os.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.platform.launcher.InstalledApp
import com.rose.os.ui.components.AnimatedCoreOrb
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.delay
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
    activeCore: CoreAgentId,
    coreState: AgentRuntimeState,
    batteryPercent: Int,
    freeStorageGb: Double,
    activeAgentCount: Int,
    onLaunchApp: (InstalledApp) -> Unit,
    onVoiceTap: () -> Unit,
    onOpenGalaxy: () -> Unit,
    onOpenOffice: () -> Unit,
    onOpenLockOverlay: () -> Unit,
    onOpenAgentChat: () -> Unit
) {
    var drawerExpanded by remember { mutableStateOf(false) }
    var showCustomizer by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var ringScale by remember { mutableFloatStateOf(1f) }
    var glowIntensity by remember { mutableFloatStateOf(0.85f) }
    var spinSpeed by remember { mutableFloatStateOf(1f) }
    var clockText by remember { mutableStateOf(currentClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            clockText = currentClock()
            delay(15_000)
        }
    }

    val expansion by animateFloatAsState(
        targetValue = if (drawerExpanded) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 240f),
        label = "drawer-expand"
    )

    val filteredApps = remember(installedApps, searchQuery) {
        val base = if (searchQuery.isBlank()) installedApps else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true)
        }
        base.take(12)
    }

    val accent = RoseColors.accentFor(activeCore)

    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        // Minimal top status strip
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(clockText.first, color = RoseColors.TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                Text(clockText.second, color = RoseColors.TextMuted, fontSize = 11.sp, letterSpacing = 1.5.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassCard(accent = accent, cornerRadius = 16.dp) {
                    Text(
                        text = "${if (batteryPercent >= 0) "$batteryPercent%" else "--"} • ${"%.1f".format(freeStorageGb.coerceAtLeast(0.0))}GB",
                        color = RoseColors.TextPrimary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                IconButton(onClick = { showCustomizer = !showCustomizer }) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Customize launcher", tint = RoseColors.TextMuted)
                }
            }
        }

        // Center futuristic circular interface & radial app drawer
        Box(
            modifier = Modifier.align(Alignment.Center).size(340.dp),
            contentAlignment = Alignment.Center
        ) {
            // Expanding radial app icons around the central orb
            if (expansion > 0.05f) {
                val radiusPx = (128f * ringScale * expansion) * androidx.compose.ui.platform.LocalDensity.current.density
                filteredApps.forEachIndexed { idx, app ->
                    val angle = (idx * 2.0 * PI / filteredApps.size.coerceAtLeast(1)) - PI / 2.0
                    val ox = (cos(angle) * radiusPx).roundToInt()
                    val oy = (sin(angle) * radiusPx).roundToInt()
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .offset { IntOffset(ox, oy) }
                            .clip(RoundedCornerShape(14.dp))
                            .background(RoseColors.Glass)
                            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable { onLaunchApp(app) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = app.label.take(2).uppercase(),
                            color = accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = app.label.take(8),
                            color = RoseColors.TextPrimary,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Central interactive ROSE Orb
            Box(
                modifier = Modifier
                    .size((190 * ringScale).dp)
                    .clip(CircleShape)
                    .clickable { drawerExpanded = !drawerExpanded },
                contentAlignment = Alignment.Center
            ) {
                AnimatedCoreOrb(
                    coreAgent = activeCore,
                    state = coreState,
                    glowIntensity = glowIntensity,
                    speedMultiplier = spinSpeed,
                    modifier = Modifier.fillMaxSize()
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        activeCore.name,
                        color = RoseColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 5.sp
                    )
                    Text(
                        if (drawerExpanded) "TAP TO CLOSE" else "$activeAgentCount ACTIVE • TAP",
                        color = accent,
                        fontSize = 9.sp,
                        letterSpacing = 1.6.sp
                    )
                }
            }
        }

        // Minimal contextual launcher actions above bottom pill
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 80.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(visible = drawerExpanded, enter = fadeIn(), exit = fadeOut()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter apps (${installedApps.size} installed)", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth(0.86f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickOrbitChip("Voice", Icons.Rounded.Mic, RoseColors.RosePrimary, onVoiceTap)
                QuickOrbitChip("Apps", Icons.Rounded.Apps, RoseColors.FridayCyan) { drawerExpanded = !drawerExpanded }
                QuickOrbitChip("Office", Icons.Rounded.Hub, RoseColors.JarvisGold, onOpenOffice)
                QuickOrbitChip("Galaxy", Icons.Rounded.Hub, Color(0xFFA78BFA), onOpenGalaxy)
                QuickOrbitChip("Lock", Icons.Rounded.Lock, RoseColors.UltronCrimson, onOpenLockOverlay)
            }

            Text(
                "Tap orb for radial apps • Tap chat pill to talk to ROSE",
                color = RoseColors.TextMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable { onOpenAgentChat() }
            )
        }

        // Optional launcher customizer panel
        AnimatedVisibility(
            visible = showCustomizer,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 66.dp)
        ) {
            GlassCard(accent = accent, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Orb Customizer", color = RoseColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Ring Size: ${"%.2f".format(ringScale)}x", color = RoseColors.TextMuted, fontSize = 11.sp)
                    Slider(value = ringScale, onValueChange = { ringScale = it }, valueRange = 0.78f..1.18f)
                    Text("Glow Intensity", color = RoseColors.TextMuted, fontSize = 11.sp)
                    Slider(value = glowIntensity, onValueChange = { glowIntensity = it }, valueRange = 0.35f..1.25f)
                    Text("Orbit Speed", color = RoseColors.TextMuted, fontSize = 11.sp)
                    Slider(value = spinSpeed, onValueChange = { spinSpeed = it }, valueRange = 0.5f..2.2f)
                }
            }
        }
    }
}

@Composable
private fun QuickOrbitChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(RoseColors.Glass)
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = RoseColors.TextPrimary, fontSize = 10.sp)
    }
}

private fun currentClock(): Pair<String, String> {
    val now = Date()
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
    val date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now).uppercase()
    return time to date
}
