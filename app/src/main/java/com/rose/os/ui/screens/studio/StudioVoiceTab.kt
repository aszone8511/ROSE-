package com.rose.os.ui.screens.studio

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rose.os.RoseApplication
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SpeakerMatcher
import com.rose.os.core.security.UserProfile
import com.rose.os.core.storage.RoseBackupCodec
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun LazyListScope.studioVoiceTabContent(
    app: RoseApplication,
    scope: CoroutineScope,
    isGuestLocked: Boolean,
    activeUser: UserProfile,
    users: List<UserProfile>,
    hasMicPerm: Boolean,
    isRecordingVoice: Boolean,
    onRecordingChange: (Boolean) -> Unit,
    newGuestName: String,
    onNewGuestNameChange: (String) -> Unit,
    onActiveUserChanged: (UserProfile) -> Unit,
    onRequestUnlockOwner: () -> Unit,
    onRequestMicPerm: () -> Unit,
    onBumpTick: () -> Unit,
    onStatusNote: (String) -> Unit
) {
    item(key = "silent-wake-settings") {
        val wakeState by com.rose.os.platform.voice.RoseVoiceService.wakeState.collectAsState()
        val wakeStatus by com.rose.os.platform.voice.RoseVoiceService.statusText.collectAsState()
        var chimeEnabled by remember {
            mutableStateOf(app.vault.getString("wake_chime_enabled", "false") == "true")
        }
        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SILENT STANDBY & WAKE", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelMedium)
                    LuminousBadge(wakeState.name.replace("_", " "), if (wakeState == com.rose.os.platform.voice.WakeState.ERROR) RoseColors.Warning else RoseColors.FridayCyan)
                }
                Text(
                    "Zero repeating beeps: standby never loops Android's SpeechRecognizer. Tap the floating Orb, Quick Settings tile, or Notification Ask button for instant voice capture (Mode A). Optional offline KWS spotter hook is ready for custom model packs (Mode B).",
                    color = RoseColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Status: $wakeStatus",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optional wake chime", color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                        Text("Default OFF for silent listening", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.Switch(
                        checked = chimeEnabled,
                        onCheckedChange = { enabled ->
                            chimeEnabled = enabled
                            app.vault.putString("wake_chime_enabled", if (enabled) "true" else "false")
                            com.rose.os.platform.voice.RoseVoiceService.refreshChimePreference(enabled)
                            onStatusNote(if (enabled) "Soft wake chime enabled." else "Silent wake mode active (no chime).")
                        },
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor = RoseColors.FridayCyan)
                    )
                }
            }
        }
    }

    item(key = "voice-profiles-card") {
        GlassCard(accent = RoseColors.Success, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("MULTI-USER VOICE PROFILES", color = RoseColors.Success, style = MaterialTheme.typography.labelMedium)
                if (isGuestLocked) {
                    Text(
                        "Guest Lock is active. Profile switching, enrollment, and guest management require Owner verification.",
                        color = RoseColors.Warning,
                        style = MaterialTheme.typography.bodySmall
                    )
                    RoseActionButton(
                        label = "Unlock Owner",
                        accent = RoseColors.UltronCrimson,
                        icon = Icons.Rounded.LockOpen,
                        variant = RoseButtonVariant.DANGER,
                        onClick = onRequestUnlockOwner
                    )
                } else {
                    Text(
                        "Tap Enroll while speaking clearly for 2s. Sensitive actions always require Android Biometric/PIN.",
                        color = RoseColors.TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    users.forEach { user ->
                        val isOwner = user.id == "owner-raza"
                        GlassCard(
                            accent = if (user.id == activeUser.id) RoseColors.Success else RoseColors.GlassBorder,
                            cornerRadius = 14.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text(user.displayName, color = RoseColors.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                        Text(user.role.label, color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    LuminousBadge(
                                        if (user.voiceSignature.isNotEmpty()) "VOICE READY" else "NO VOICE",
                                        if (user.voiceSignature.isNotEmpty()) RoseColors.Success else RoseColors.TextDim
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        RoseActionButton(
                                            label = if (user.id == activeUser.id) "Active" else "Switch",
                                            accent = RoseColors.Success,
                                            variant = if (user.id == activeUser.id) RoseButtonVariant.PRIMARY else RoseButtonVariant.TONAL,
                                            compact = true,
                                            onClick = { onActiveUserChanged(user) }
                                        )
                                    }
                                    item {
                                        RoseActionButton(
                                            label = if (isRecordingVoice) "Recording..." else "Enroll",
                                            accent = RoseColors.FridayCyan,
                                            icon = Icons.Rounded.Mic,
                                            enabled = !isRecordingVoice,
                                            compact = true,
                                            onClick = {
                                                if (!hasMicPerm) {
                                                    onRequestMicPerm()
                                                } else {
                                                    onRecordingChange(true)
                                                    onStatusNote("Speak clearly for 2 seconds to enroll ${user.displayName}...")
                                                    scope.launch {
                                                        val res = withContext(Dispatchers.IO) { app.voiceEngine.captureVoiceSignature(2200) }
                                                        res.onSuccess { vec ->
                                                            val updated = user.copy(voiceSignature = vec)
                                                            withContext(Dispatchers.IO) { app.db.upsertUser(updated) }
                                                            if (activeUser.id == updated.id) onActiveUserChanged(updated)
                                                            onStatusNote("Enrolled voice profile for ${user.displayName}!")
                                                            onBumpTick()
                                                        }.onFailure { e -> onStatusNote(e.message ?: "Voice enrollment failed.") }
                                                        onRecordingChange(false)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    if (!isOwner) {
                                        item {
                                            RoseActionButton(
                                                label = "Remove",
                                                accent = RoseColors.UltronCrimson,
                                                icon = Icons.Rounded.DeleteOutline,
                                                variant = RoseButtonVariant.DANGER,
                                                compact = true,
                                                onClick = {
                                                    scope.launch {
                                                        val deleted = withContext(Dispatchers.IO) { app.db.deleteUser(user.id) }
                                                        if (deleted) {
                                                            if (activeUser.id == user.id) {
                                                                users.firstOrNull { it.id == "owner-raza" }?.let(onActiveUserChanged)
                                                            }
                                                            onStatusNote("Removed guest ${user.displayName}.")
                                                            onBumpTick()
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                                if (!isOwner) {
                                    val toggleableCaps = listOf(
                                        RoseCapability.OPEN_APPS to "Apps",
                                        RoseCapability.WEB_RESEARCH to "Research",
                                        RoseCapability.CAMERA_VISION to "Camera",
                                        RoseCapability.SCREEN_CONTROL to "Screen",
                                        RoseCapability.SYSTEM_FILES to "Files/Mem"
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        items(toggleableCaps) { (cap, shortLabel) ->
                                            val enabled = cap in user.grantedCapabilities
                                            RoseChip(
                                                label = if (enabled) "✓ $shortLabel" else shortLabel,
                                                selected = enabled,
                                                accent = RoseColors.Success,
                                                onClick = {
                                                    val nextCaps = if (enabled) user.grantedCapabilities - cap else user.grantedCapabilities + cap
                                                    val updated = user.copy(grantedCapabilities = nextCaps)
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { app.db.upsertUser(updated) }
                                                        if (activeUser.id == updated.id) onActiveUserChanged(updated)
                                                        onStatusNote("${if (enabled) "Revoked" else "Granted"} $shortLabel for ${user.displayName}.")
                                                        onBumpTick()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    RoseActionButton(
                        label = "Test Speaker Match",
                        accent = RoseColors.JarvisGold,
                        icon = Icons.Rounded.GraphicEq,
                        enabled = !isRecordingVoice,
                        onClick = {
                            if (!hasMicPerm) {
                                onRequestMicPerm()
                            } else {
                                onRecordingChange(true)
                                onStatusNote("Speak for 2 seconds to identify speaker...")
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { app.voiceEngine.captureVoiceSignature(2200) }
                                    res.onSuccess { vec ->
                                        val match = SpeakerMatcher.identify(vec.toFloatArray(), users, threshold = 0.85f)
                                        if (match != null) {
                                            onActiveUserChanged(match.profile)
                                            onStatusNote("Matched ${match.profile.displayName} (${(match.confidence * 100).toInt()}%)!")
                                        } else {
                                            onStatusNote("No enrolled voice matched above 85%.")
                                        }
                                    }.onFailure { e -> onStatusNote(e.message ?: "Test failed.") }
                                    onRecordingChange(false)
                                }
                            }
                        }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoseHudInput(
                            value = newGuestName,
                            onValueChange = onNewGuestNameChange,
                            placeholder = "Authorized guest name",
                            accent = RoseColors.Success,
                            leadingIcon = Icons.Rounded.VerifiedUser,
                            showClear = true,
                            modifier = Modifier.weight(1f)
                        )
                        RoseActionButton(
                            label = "Add",
                            accent = RoseColors.Success,
                            icon = Icons.Rounded.PersonAdd,
                            variant = RoseButtonVariant.PRIMARY,
                            enabled = newGuestName.isNotBlank(),
                            compact = true,
                            onClick = {
                                val cleanName = newGuestName.trim()
                                val guest = UserProfile(
                                    id = RoseBackupCodec.sanitizeGuestId(cleanName),
                                    displayName = cleanName,
                                    role = AccessLevel.TRUSTED_GUEST,
                                    grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS, RoseCapability.WEB_RESEARCH),
                                    communicationStyle = "Friendly and concise within guest limits"
                                )
                                scope.launch {
                                    withContext(Dispatchers.IO) { app.db.upsertUser(guest) }
                                    onNewGuestNameChange("")
                                    onStatusNote("Added guest ${guest.displayName} (${guest.id}).")
                                    onBumpTick()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
