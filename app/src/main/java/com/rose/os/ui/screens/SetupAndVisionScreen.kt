package com.rose.os.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rose.os.RoseApplication
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.theme.RoseColors

@Composable
fun SetupAndVisionScreen(
    app: RoseApplication,
    activeUser: UserProfile,
    onActiveUserChanged: (UserProfile) -> Unit,
    onOpenLockOverlay: () -> Unit,
    onStartVoiceService: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accConnected by RoseAccessibilityService.isConnected.collectAsState()
    val notifConnected by RoseNotificationListenerService.isConnected.collectAsState()

    var tick by remember { mutableIntStateOf(0) }
    var statusNote by remember { mutableStateOf("Keys are encrypted locally inside Android Keystore (AES-256-GCM).") }
    var showCameraPreview by remember { mutableStateOf(false) }
    var newGuestName by remember { mutableStateOf("") }

    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasMicPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPerm = results[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasMicPerm = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPerm
        statusNote = "Permissions updated."
    }

    val users = remember(tick) { app.db.listUsers() }
    val learnedApps = remember(tick) { app.db.listLearnedApps() }
    val lessons = remember(tick) { app.selfImprovement.lessons() }
    val secEvents = remember(tick) { app.db.listSecurityEvents(8) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 82.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("SYSTEM SETUP & STUDIO", color = RoseColors.RosePrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text(statusNote, color = RoseColors.TextMuted, fontSize = 11.sp)
        }

        // 1. Free AI Provider Vault
        item {
            GlassCard(accent = RoseColors.JarvisGold, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Free AI Providers (\$0 Budget)", color = RoseColors.JarvisGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Add any free key below (stored encrypted locally) or use Ollama in Termux.", color = RoseColors.TextMuted, fontSize = 11.sp)
                    FreeProviderPresets.defaults().forEach { preset ->
                        var keyText by remember(preset.id, tick) { mutableStateOf(app.vault.getSecret("api_key_${preset.id}")) }
                        var modelText by remember(preset.id, tick) { mutableStateOf(app.vault.getString("model_${preset.id}", preset.model)) }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(preset.displayName, color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            OutlinedTextField(
                                value = modelText,
                                onValueChange = { modelText = it },
                                label = { Text("Model", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!preset.baseUrl.startsWith("http://127.0.0.1")) {
                                OutlinedTextField(
                                    value = keyText,
                                    onValueChange = { keyText = it },
                                    label = { Text("Free API Key", fontSize = 10.sp) },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Button(
                                onClick = {
                                    app.vault.putSecret("api_key_${preset.id}", keyText.trim())
                                    app.vault.putString("model_${preset.id}", modelText.trim())
                                    statusNote = "Saved ${preset.displayName} securely in Keystore."
                                    tick++
                                }
                            ) {
                                Text("Save ${preset.id}", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 2. Android Permissions & Bridges
        item {
            GlassCard(accent = RoseColors.FridayCyan, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Android System Bridges", color = RoseColors.FridayCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("• Accessibility (See & Tap Screen): ${if (accConnected) "CONNECTED" else "Not enabled"}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    Text("• Notification Awareness: ${if (notifConnected) "CONNECTED" else "Not enabled"}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    Text("• Mic Permission: ${if (hasMicPerm) "GRANTED" else "Missing"} | Camera: ${if (hasCameraPerm) "GRANTED" else "Missing"}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    Text("• Termux: ${if (app.termuxBridge.isTermuxInstalled()) "INSTALLED" else "Not installed"} | Termux:API: ${if (app.termuxBridge.isTermuxApiInstalled()) "INSTALLED" else "Not installed"}", color = RoseColors.TextPrimary, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { app.systemBridge.openAccessibilitySettings() }) { Text("Accessibility", fontSize = 10.sp) }
                        OutlinedButton(onClick = { app.systemBridge.openDefaultHomeSettings() }) { Text("Set Home", fontSize = 10.sp) }
                        OutlinedButton(onClick = { app.systemBridge.openNotificationListenerSettings() }) { Text("Notifications", fontSize = 10.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS))
                            }
                        ) { Text("Grant Mic/Cam", fontSize = 10.sp) }
                        OutlinedButton(onClick = onStartVoiceService) { Text("Wake Service", fontSize = 10.sp) }
                        OutlinedButton(onClick = onOpenLockOverlay) { Text("Lock Overlay", fontSize = 10.sp) }
                    }
                }
            }
        }

        // 3. Camera Vision Preview (on demand)
        item {
            GlassCard(accent = RoseColors.RosePrimary, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Camera Vision Module", color = RoseColors.RosePrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            enabled = hasCameraPerm,
                            onClick = { showCameraPreview = !showCameraPreview }
                        ) {
                            Text(if (showCameraPreview) "Hide" else "Open Camera", fontSize = 10.sp)
                        }
                    }
                    if (!hasCameraPerm) {
                        Text("Grant Camera permission above to enable live preview.", color = RoseColors.TextMuted, fontSize = 11.sp)
                    } else if (showCameraPreview) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(210.dp),
                            factory = { ctx ->
                                val pv = PreviewView(ctx)
                                val future = ProcessCameraProvider.getInstance(ctx)
                                future.addListener({
                                    val provider = future.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = pv.surfaceProvider
                                    }
                                    runCatching {
                                        provider.unbindAll()
                                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                pv
                            }
                        )
                    }
                }
            }
        }

        // 4. Multi-User Recognition & Guest Access
        item {
            GlassCard(accent = RoseColors.Success, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Multi-User & Voice Profiles", color = RoseColors.Success, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    users.forEach { user ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${user.displayName} (${user.role.label})${if (user.voiceSignature.isNotEmpty()) " • Voice enrolled" else ""}",
                                color = if (user.id == activeUser.id) RoseColors.Success else RoseColors.TextPrimary,
                                fontSize = 12.sp
                            )
                            OutlinedButton(onClick = { onActiveUserChanged(user) }) {
                                Text(if (user.id == activeUser.id) "Active" else "Use", fontSize = 10.sp)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = newGuestName,
                            onValueChange = { newGuestName = it },
                            placeholder = { Text("Authorized guest name", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = newGuestName.isNotBlank(),
                            onClick = {
                                val guest = UserProfile(
                                    id = "guest-${newGuestName.trim().lowercase().replace(" ", "-")}",
                                    displayName = newGuestName.trim(),
                                    role = AccessLevel.TRUSTED_GUEST,
                                    grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS, RoseCapability.WEB_RESEARCH),
                                    communicationStyle = "Friendly and helpful within guest permissions"
                                )
                                app.db.upsertUser(guest)
                                newGuestName = ""
                                statusNote = "Added authorized guest ${guest.displayName}."
                                tick++
                            }
                        ) { Text("Add", fontSize = 11.sp) }
                    }
                }
            }
        }

        // 5. Termux Self-Edit & Offline Ollama Scripts
        item {
            GlassCard(accent = RoseColors.UltronSlate, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Self-Editing & Local Termux Bridge", color = RoseColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("All edits happen on a safe git branch and must pass unit tests before merging.", color = RoseColors.TextMuted, fontSize = 11.sp)
                    Text(app.termuxBridge.selfEditScript(), color = RoseColors.FridayCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            app.systemBridge.writeClipboard("ROSE Self-Edit", app.termuxBridge.selfEditScript())
                            statusNote = "Copied self-edit script to clipboard."
                        }) { Text("Copy Script", fontSize = 10.sp) }
                        OutlinedButton(onClick = {
                            app.systemBridge.writeClipboard("ROSE Ollama", app.termuxBridge.ollamaSetupScript())
                            statusNote = "Copied Ollama Termux script."
                        }) { Text("Copy Ollama", fontSize = 10.sp) }
                    }
                }
            }
        }

        // 6. Learned App Maps, Self-Improvement Lessons & Security Events
        item {
            GlassCard(accent = RoseColors.UltronCrimson, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Memory & Audit Logs", color = RoseColors.UltronCrimson, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Learned App Structures: ${learnedApps.size}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    learnedApps.take(4).forEach { a ->
                        Text("• ${a.appLabel} (${a.visitCount} visits): ${a.knownElements.take(5).joinToString(", ")}", color = RoseColors.TextMuted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Self-Improvement Lessons: ${lessons.size}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    lessons.take(3).forEach { l ->
                        Text("• ${l.problem} -> ${l.improvement}", color = RoseColors.TextMuted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Recent Security Events: ${secEvents.size}", color = RoseColors.TextPrimary, fontSize = 12.sp)
                    secEvents.take(3).forEach { s ->
                        Text("• [${s.eventType}] ${s.detail}", color = RoseColors.TextMuted, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}
