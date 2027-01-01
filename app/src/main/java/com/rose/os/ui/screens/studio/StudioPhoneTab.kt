package com.rose.os.ui.screens.studio

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.system.CapturedNotification
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

fun LazyListScope.studioPhoneTabContent(
    app: RoseApplication,
    scope: CoroutineScope,
    lifecycleOwner: LifecycleOwner,
    isGuestLocked: Boolean,
    accConnected: Boolean,
    notifConnected: Boolean,
    hasMicPerm: Boolean,
    hasCameraPerm: Boolean,
    wakeRunning: Boolean,
    canDrawOverlays: Boolean,
    ignoringBattery: Boolean,
    termuxInstalled: Boolean,
    capturedNotes: List<CapturedNotification>,
    showCameraPreview: Boolean,
    onToggleCameraPreview: () -> Unit,
    visionPrompt: String,
    onVisionPromptChange: (String) -> Unit,
    visionResult: String?,
    onVisionResultChange: (String?) -> Unit,
    visionBusy: Boolean,
    onVisionBusyChange: (Boolean) -> Unit,
    imageCaptureRef: ImageCapture?,
    onImageCaptureRef: (ImageCapture?) -> Unit,
    diagNotes: Map<String, String>,
    onUpdateDiag: (String, String) -> Unit,
    onRequestPerms: (Array<String>) -> Unit,
    onToggleWakeService: () -> Unit,
    onOpenLockOverlay: () -> Unit,
    onSummarizeNotifications: (String) -> Unit,
    onRunTermuxCommand: (String) -> Unit,
    onStatusNote: (String) -> Unit
) {
    // 1. Live On-Device Diagnostics Checklist (real checks, zero mock statuses!)
    item(key = "on-device-diagnostics") {
        val readyCount = listOf(accConnected, notifConnected, hasMicPerm, hasCameraPerm, wakeRunning, canDrawOverlays, ignoringBattery, termuxInstalled).count { it }
        GlassCard(accent = RoseColors.Success, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ON-DEVICE DIAGNOSTICS", color = RoseColors.Success, style = MaterialTheme.typography.labelMedium)
                        Text("Verify real Android hardware bridges on your phone", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    LuminousBadge("$readyCount/8 READY", if (readyCount >= 6) RoseColors.Success else RoseColors.Warning)
                }

                DiagnosticRow(
                    title = "Accessibility Screen Reader",
                    ok = accConnected,
                    result = diagNotes["acc"],
                    actionLabel = if (accConnected) "Snapshot" else "Enable"
                ) {
                    if (accConnected) {
                        val snap = RoseAccessibilityService.instance?.captureSnapshot()
                        val msg = if (snap != null) "${snap.elements.size} UI node(s) read in ${snap.packageName}" else "No active window snapshot returned."
                        onUpdateDiag("acc", msg)
                        onStatusNote("Accessibility test: $msg")
                    } else {
                        app.systemBridge.openAccessibilitySettings()
                    }
                }

                DiagnosticRow(
                    title = "Text-to-Speech (TTS)",
                    ok = true,
                    statusOverride = "TEST",
                    result = diagNotes["tts"],
                    actionLabel = "Speak"
                ) {
                    app.voiceEngine.speak("ROSE diagnostics nominal. All voice circuits ready.")
                    onUpdateDiag("tts", "Dispatched voice phrase to Android TTS engine.")
                    onStatusNote("Spoke test phrase — verify you heard audio.")
                }

                DiagnosticRow(
                    title = "Wake Mic & Cross-App Overlay",
                    ok = hasMicPerm && canDrawOverlays && wakeRunning,
                    result = diagNotes["wake"],
                    actionLabel = if (!hasMicPerm) "Grant" else if (!canDrawOverlays) "Overlay" else if (wakeRunning) "Stop" else "Start"
                ) {
                    when {
                        !hasMicPerm -> onRequestPerms(arrayOf(Manifest.permission.RECORD_AUDIO))
                        !canDrawOverlays -> app.systemBridge.openOverlaySettings()
                        else -> {
                            onToggleWakeService()
                            onUpdateDiag("wake", if (wakeRunning) "Stopping wake listener." else "Starting wake listener.")
                        }
                    }
                }

                DiagnosticRow(
                    title = "Termux RUN_COMMAND Bridge",
                    ok = termuxInstalled,
                    result = diagNotes["termux"],
                    actionLabel = "Ping"
                ) {
                    if (!termuxInstalled) {
                        val msg = "Termux not installed — install from F-Droid / GitHub Releases."
                        onUpdateDiag("termux", msg)
                        onStatusNote(msg)
                    } else if (isGuestLocked) {
                        onUpdateDiag("termux", "Blocked in Guest Mode — verify Owner first.")
                    } else {
                        onRunTermuxCommand("echo ROSE_DIAG_OK && date")
                        onUpdateDiag("termux", "Opened ULTRON gate in Talk to run echo ping.")
                    }
                }
            }
        }
    }

    item(key = "privacy-and-overlay-controls") {
        var passiveLearn by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(app.vault.getString("accessibility_passive_learning", "false") == "true")
        }
        var orbEnabled by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(app.vault.getString("overlay_orb_enabled", "true") != "false")
        }
        var blocklistText by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(app.vault.getString("accessibility_blocked_packages", ""))
        }
        GlassCard(accent = RoseColors.NeuralViolet, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("CROSS-APP ORB & PRIVACY GUARD", color = RoseColors.NeuralViolet, style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating assistant orb", color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                        Text("Access ROSE over Chrome, WhatsApp & YouTube", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.Switch(
                        checked = orbEnabled,
                        onCheckedChange = { enabled ->
                            orbEnabled = enabled
                            app.vault.putString("overlay_orb_enabled", if (enabled) "true" else "false")
                            if (enabled && canDrawOverlays) {
                                com.rose.os.platform.voice.RoseVoiceService.showOverlayOrb()
                            } else {
                                com.rose.os.platform.voice.RoseVoiceService.hideOverlayOrb()
                            }
                            onStatusNote(if (enabled) "Floating orb enabled." else "Floating orb hidden.")
                        },
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor = RoseColors.FridayCyan)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Passive app-structure learning", color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                        Text("Default OFF · Banking, UPI & password fields always blocked", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.Switch(
                        checked = passiveLearn,
                        onCheckedChange = { enabled ->
                            passiveLearn = enabled
                            app.setAccessibilityPassiveLearning(enabled)
                            onStatusNote(if (enabled) "Opt-in app-structure learning ON." else "Passive screen scraping OFF.")
                        },
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor = RoseColors.Success)
                    )
                }
                RoseHudInput(
                    value = blocklistText,
                    onValueChange = { blocklistText = it },
                    placeholder = "Extra blocked packages (comma-separated)",
                    accent = RoseColors.NeuralViolet,
                    showClear = true
                )
                RoseActionButton(
                    label = "Save Blocklist",
                    accent = RoseColors.NeuralViolet,
                    compact = true,
                    onClick = {
                        val set = blocklistText.split(",", "\n").map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        app.setAccessibilityBlockedPackages(set)
                        onStatusNote("Saved ${set.size} custom blocked package(s).")
                    }
                )
            }
        }
    }

    // 2. System Bridges & Quick Permissions
    item(key = "system-bridges") {
        GlassCard(accent = RoseColors.FridayCyan, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SYSTEM BRIDGES & PERMISSIONS", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelMedium)
                StatusLine("Accessibility (See & Tap)", accConnected)
                StatusLine("Notification Awareness", notifConnected)
                StatusLine("Microphone Permission", hasMicPerm)
                StatusLine("Camera Permission", hasCameraPerm)
                StatusLine("Always-Listening Wake Service", wakeRunning)
                StatusLine("Overlay Pill (Cross-App HUD)", canDrawOverlays)
                StatusLine("Battery Unrestricted", ignoringBattery)
                StatusLine("Termux Installed", termuxInstalled)

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        RoseActionButton("Grant Mic/Cam", RoseColors.RosePrimary, icon = Icons.Rounded.HealthAndSafety, compact = true, onClick = {
                            val perms = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                add(Manifest.permission.CAMERA)
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }.toTypedArray()
                            onRequestPerms(perms)
                        })
                    }
                    item {
                        RoseActionButton(
                            if (wakeRunning) "Stop Wake" else "Start Wake",
                            if (wakeRunning) RoseColors.UltronCrimson else RoseColors.Success,
                            icon = Icons.Rounded.Hearing,
                            compact = true,
                            onClick = onToggleWakeService
                        )
                    }
                    item {
                        RoseActionButton("Overlay", RoseColors.JarvisGold, icon = Icons.Rounded.Layers, compact = true, onClick = {
                            app.systemBridge.openOverlaySettings()
                        })
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        RoseActionButton("Battery", RoseColors.FridayCyan, icon = Icons.Rounded.BatteryChargingFull, compact = true, onClick = {
                            app.systemBridge.openBatteryOptimizationSettings()
                        })
                    }
                    item {
                        RoseActionButton("Accessibility", RoseColors.FridayCyan, icon = Icons.Rounded.Accessibility, compact = true, onClick = {
                            app.systemBridge.openAccessibilitySettings()
                        })
                    }
                    item {
                        RoseActionButton("Home App", RoseColors.JarvisGold, icon = Icons.Rounded.Home, compact = true, onClick = {
                            app.systemBridge.openDefaultHomeSettings()
                        })
                    }
                    item {
                        RoseActionButton("Notifications", RoseColors.FridayCyan, icon = Icons.Rounded.Notifications, compact = true, onClick = {
                            app.systemBridge.openNotificationListenerSettings()
                        })
                    }
                    item {
                        RoseActionButton("Lock", RoseColors.UltronCrimson, icon = Icons.Rounded.Lock, variant = RoseButtonVariant.DANGER, compact = true, onClick = onOpenLockOverlay)
                    }
                }
                Text(
                    "Tip: Enable Overlay HUD & Battery Unrestricted so saying \"Hey Jarvis\", \"Friday\", \"Ultron\", or \"Rose\" wakes ROSE across apps.",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    // 3. Notification Digest
    item(key = "notif-digest") {
        GlassCard(accent = RoseColors.JarvisGold, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isGuestLocked) "NOTIFICATION DIGEST" else "NOTIFICATION DIGEST (${capturedNotes.size})",
                        color = RoseColors.JarvisGold,
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (!isGuestLocked && capturedNotes.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoseActionButton("Summarize", RoseColors.FridayCyan, icon = Icons.Rounded.RecordVoiceOver, compact = true, onClick = {
                                val text = capturedNotes.take(10).joinToString("\n") { "- ${it.title}: ${it.text}" }
                                onSummarizeNotifications("Summarize these phone notifications briefly and highlight anything urgent:\n$text")
                            })
                            RoseActionButton("Clear", RoseColors.UltronCrimson, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                                RoseNotificationListenerService.clear()
                            })
                        }
                    }
                }
                if (isGuestLocked) {
                    Text("Locked in Guest Mode — verify Owner to view or summarize phone notifications.", color = RoseColors.Warning, style = MaterialTheme.typography.bodySmall)
                } else if (capturedNotes.isEmpty()) {
                    Text(
                        if (notifConnected) "No alerts captured yet." else "Enable Notification Awareness above to digest alerts.",
                        color = RoseColors.TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    capturedNotes.take(6).forEach { n ->
                        Text("• ${n.title}: ${n.text}", color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                }
            }
        }
    }

    // 4. Live Camera Vision AI
    item(key = "camera-vision-ai") {
        val context = LocalContext.current
        GlassCard(accent = RoseColors.RosePrimary, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("CAMERA VISION AI", color = RoseColors.RosePrimary, style = MaterialTheme.typography.labelMedium)
                    RoseActionButton(
                        label = if (showCameraPreview) "Hide" else "Open",
                        accent = RoseColors.RosePrimary,
                        icon = Icons.Rounded.CameraAlt,
                        compact = true,
                        enabled = hasCameraPerm && !isGuestLocked,
                        onClick = onToggleCameraPreview
                    )
                }
                if (isGuestLocked) {
                    Text("Locked in Guest Mode — verify Owner to use Camera Vision AI.", color = RoseColors.Warning, style = MaterialTheme.typography.bodySmall)
                } else if (!hasCameraPerm) {
                    Text("Tap 'Grant Mic/Cam' above to enable live camera analysis.", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                } else if (showCameraPreview) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(216.dp).clip(RoundedCornerShape(14.dp)),
                        factory = { ctx ->
                            val pv = PreviewView(ctx)
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                val provider = future.get()
                                val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                                onImageCaptureRef(capture)
                                runCatching {
                                    provider.unbindAll()
                                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            pv
                        }
                    )
                    RoseHudInput(visionPrompt, onVisionPromptChange, "Ask about the camera scene...", RoseColors.RosePrimary, showClear = true)
                    RoseActionButton(
                        label = if (visionBusy) "Analyzing..." else "Analyze Scene",
                        accent = RoseColors.FridayCyan,
                        icon = Icons.Rounded.CameraAlt,
                        variant = RoseButtonVariant.PRIMARY,
                        enabled = !visionBusy && imageCaptureRef != null,
                        onClick = {
                            val capture = imageCaptureRef ?: return@RoseActionButton
                            onVisionBusyChange(true)
                            onVisionResultChange(null)
                            onStatusNote("Capturing frame for vision AI...")
                            capture.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        scope.launch {
                                            val b64 = withContext(Dispatchers.IO) {
                                                var rawBmp: Bitmap? = null
                                                var rotatedBmp: Bitmap? = null
                                                var scaledBmp: Bitmap? = null
                                                try {
                                                    val buf = image.planes[0].buffer
                                                    val bytes = ByteArray(buf.remaining())
                                                    buf.get(bytes)
                                                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                                                    rawBmp = decoded
                                                    val rotation = image.imageInfo.rotationDegrees
                                                    val upright = if (rotation != 0) {
                                                        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                                                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                                                            rotatedBmp = it
                                                        }
                                                    } else decoded
                                                    val maxSide = 768f
                                                    val scale = (maxSide / maxOf(upright.width, upright.height)).coerceAtMost(1f)
                                                    val finalBmp = if (scale < 1f) {
                                                        Bitmap.createScaledBitmap(
                                                            upright,
                                                            (upright.width * scale).toInt().coerceAtLeast(1),
                                                            (upright.height * scale).toInt().coerceAtLeast(1),
                                                            true
                                                        ).also { scaledBmp = it }
                                                    } else upright
                                                    val out = ByteArrayOutputStream()
                                                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
                                                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                                } finally {
                                                    if (scaledBmp != null && scaledBmp !== rotatedBmp && scaledBmp !== rawBmp) scaledBmp?.recycle()
                                                    if (rotatedBmp != null && rotatedBmp !== rawBmp) rotatedBmp?.recycle()
                                                    rawBmp?.recycle()
                                                    image.close()
                                                }
                                            }
                                            if (b64 == null) {
                                                onVisionResultChange("Could not decode camera frame.")
                                                onStatusNote("Camera decode failed.")
                                            } else {
                                                val res = app.aiRouter().analyzeImage(visionPrompt.ifBlank { "Describe this image." }, b64, "image/jpeg")
                                                onVisionResultChange(if (res.success) "${res.text}\n(${res.model} · ${res.latencyMs}ms)" else res.text)
                                                onStatusNote(if (res.success) "Scene analyzed!" else (res.error ?: "Vision failed"))
                                            }
                                            onVisionBusyChange(false)
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        onVisionResultChange("Capture failed: ${exception.message}")
                                        onVisionBusyChange(false)
                                    }
                                }
                            )
                        }
                    )
                    visionResult?.let {
                        Text(it, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    title: String,
    ok: Boolean,
    result: String?,
    actionLabel: String,
    statusOverride: String? = null,
    onAction: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                Text(title, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                if (!result.isNullOrBlank()) {
                    Text(result, color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                LuminousBadge(
                    text = statusOverride ?: if (ok) "OK" else "CHECK",
                    color = if (statusOverride != null) RoseColors.FridayCyan else if (ok) RoseColors.Success else RoseColors.Warning
                )
                RoseActionButton(actionLabel, RoseColors.FridayCyan, variant = RoseButtonVariant.OUTLINE, compact = true, onClick = onAction)
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
        LuminousBadge(if (ok) "ONLINE" else "OFF", if (ok) RoseColors.Success else RoseColors.TextDim, pulsing = ok)
    }
}
