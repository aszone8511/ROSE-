package com.rose.os.ui.screens.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.RoseApplication
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.storage.RoseBackupCodec
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.platform.storage.LearnedAppStructure
import com.rose.os.platform.storage.MemoryRecord
import com.rose.os.platform.storage.SecurityEventRecord
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseCollapsibleCard
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun LazyListScope.studioMemoryTabContent(
    app: RoseApplication,
    scope: CoroutineScope,
    isGuestLocked: Boolean,
    workspaceFiles: List<WorkspaceFileInfo>,
    memories: List<MemoryRecord>,
    learnedApps: List<LearnedAppStructure>,
    lessons: List<LessonEntry>,
    secEvents: List<SecurityEventRecord>,
    expandedSection: String,
    onToggleSection: (String) -> Unit,
    onRequestUnlockOwner: () -> Unit,
    onPreviewFile: (String) -> Unit,
    onSafExport: () -> Unit,
    onSafImport: () -> Unit,
    onRunTermuxCommand: (String) -> Unit,
    onBumpTick: () -> Unit,
    onStatusNote: (String) -> Unit
) {
    if (isGuestLocked) {
        item(key = "memory-guest-locked") {
            GlassCard(accent = RoseColors.UltronCrimson, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("PRIVATE DATA LOCKED", color = RoseColors.UltronCrimson, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(
                        "Guest Lock is active. Workspace files, memories, learned apps, backups, and Termux self-editing require Owner verification.",
                        color = RoseColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    RoseActionButton(
                        label = "Unlock Owner",
                        accent = RoseColors.UltronCrimson,
                        icon = Icons.Rounded.LockOpen,
                        variant = RoseButtonVariant.DANGER,
                        onClick = onRequestUnlockOwner
                    )
                }
            }
        }
        return
    }

    // KPI summary strip
    item(key = "memory-kpis") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoseKpiTile("${workspaceFiles.size}", "Files", RoseColors.JarvisGold, Modifier.weight(1f))
            RoseKpiTile("${memories.size}", "Memories", RoseColors.RosePrimary, Modifier.weight(1f))
            RoseKpiTile("${learnedApps.size}", "Apps", RoseColors.FridayCyan, Modifier.weight(1f))
            RoseKpiTile("${secEvents.size}", "Events", RoseColors.UltronCrimson, Modifier.weight(1f))
        }
    }

    // Collapsible Workspace Files
    item(key = "sec-files") {
        RoseCollapsibleCard(
            title = "WORKSPACE FILES (${workspaceFiles.size})",
            subtitle = "Created HTML/CSS/JS pages & artifacts",
            accent = RoseColors.JarvisGold,
            expanded = expandedSection == "files",
            onToggle = { onToggleSection("files") }
        ) {
            if (workspaceFiles.isEmpty()) {
                Text(
                    "Ask JARVIS in Talk: \"Build a dark sci-fi landing page\" — ROSE will save real files here & preview them!",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                workspaceFiles.take(15).forEach { f ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(f.relativePath, color = RoseColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(RoseFormatters.formatBytes(f.sizeBytes), color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (f.isHtml) {
                                RoseActionButton("", RoseColors.FridayCyan, icon = Icons.Rounded.Visibility, compact = true, onClick = { onPreviewFile(f.relativePath) })
                            }
                            RoseActionButton("", RoseColors.Success, icon = Icons.Rounded.Download, compact = true, onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { app.workspaceStore.exportToDownloads(f.relativePath) }
                                    onStatusNote(res.fold(onSuccess = { "Exported to $it" }, onFailure = { it.message ?: "Export failed" }))
                                }
                            })
                            RoseActionButton("", RoseColors.UltronCrimson, icon = Icons.Rounded.DeleteOutline, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { app.workspaceStore.deleteFile(f.relativePath) }
                                    app.notifyWorkspaceChanged()
                                    onBumpTick()
                                }
                            })
                        }
                    }
                }
            }
        }
    }

    // Collapsible Portable Backup (No Secrets)
    item(key = "sec-backup") {
        RoseCollapsibleCard(
            title = "PORTABLE BACKUP (NO SECRETS)",
            subtitle = "SAF file picker, Downloads, or Clipboard JSON",
            accent = RoseColors.Success,
            expanded = expandedSection == "backup",
            onToggle = { onToggleSection("backup") }
        ) {
            Text(
                "Exports memories, learned apps, lessons, profiles, and Marketplace state as JSON. API keys are never included.",
                color = RoseColors.TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { RoseActionButton("Save File…", RoseColors.Success, icon = Icons.Rounded.SaveAs, compact = true, onClick = onSafExport) }
                item { RoseActionButton("Load File…", RoseColors.JarvisGold, icon = Icons.Rounded.FileOpen, compact = true, onClick = onSafImport) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    RoseActionButton("Downloads", RoseColors.Success, icon = Icons.Rounded.Download, compact = true, onClick = {
                        scope.launch {
                            val msg = withContext(Dispatchers.IO) {
                                val json = RoseBackupCodec.encode(app.db.exportBackupBundle(app.marketplace.listAll()))
                                app.workspaceStore.writeFile("rose-backup.json", json).fold(
                                    onSuccess = {
                                        app.workspaceStore.exportToDownloads("rose-backup.json").fold(
                                            onSuccess = { path -> "Backup saved to $path (no API keys included)." },
                                            onFailure = { "Saved rose-backup.json to workspace (Downloads export failed: ${it.message})." }
                                        )
                                    },
                                    onFailure = { "Backup save failed: ${it.message}" }
                                )
                            }
                            app.notifyWorkspaceChanged()
                            onStatusNote(msg)
                            onBumpTick()
                        }
                    })
                }
                item {
                    RoseActionButton("Copy JSON", RoseColors.FridayCyan, icon = Icons.Rounded.ContentCopy, compact = true, onClick = {
                        scope.launch {
                            val json = withContext(Dispatchers.IO) {
                                RoseBackupCodec.encode(app.db.exportBackupBundle(app.marketplace.listAll()))
                            }
                            app.systemBridge.writeClipboard("ROSE Backup (No Secrets)", json)
                            onStatusNote("Copied portable JSON backup (${json.length} chars) to clipboard.")
                        }
                    })
                }
                item {
                    RoseActionButton("Restore Clip", RoseColors.JarvisGold, icon = Icons.Rounded.Restore, compact = true, onClick = {
                        val raw = app.systemBridge.readClipboard()
                        if (raw.isBlank()) {
                            onStatusNote("Clipboard is empty — copy a rose-backup.json first.")
                        } else {
                            scope.launch {
                                val outcome = withContext(Dispatchers.IO) {
                                    RoseBackupCodec.decode(raw).map { bundle ->
                                        val summary = app.db.importBackupBundle(bundle)
                                        val exts = app.db.listExtensions()
                                        if (exts.isNotEmpty()) app.marketplace.replaceAll(exts)
                                        app.selfImprovement.replaceAll(app.db.listLessons(limit = 200))
                                        app.db.logSecurityEvent("BACKUP_RESTORE", summary.take(120))
                                        summary
                                    }
                                }
                                onStatusNote(outcome.fold(onSuccess = { it }, onFailure = { "Restore rejected: ${it.message}" }))
                                onBumpTick()
                            }
                        }
                    })
                }
            }
        }
    }

    // Collapsible Termux Safe Self-Edit Branch
    item(key = "sec-termux") {
        RoseCollapsibleCard(
            title = "TERMUX SAFE SELF-EDIT BRANCH",
            subtitle = "Isolated git branch with ULTRON diff & revert gates",
            accent = RoseColors.FridayCyan,
            expanded = expandedSection == "termux",
            onToggle = { onToggleSection("termux") }
        ) {
            Text(app.termuxBridge.selfEditScript(), color = RoseColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    RoseActionButton("Copy Script", RoseColors.FridayCyan, icon = Icons.Rounded.ContentCopy, compact = true, onClick = {
                        app.systemBridge.writeClipboard("ROSE Self-Edit", app.termuxBridge.selfEditScript())
                        onStatusNote("Copied safe git-branch script to clipboard.")
                    })
                }
                item {
                    RoseActionButton("Status & Diff", RoseColors.JarvisGold, icon = Icons.Rounded.Difference, compact = true, onClick = {
                        onRunTermuxCommand(app.termuxBridge.statusAndDiffCommand())
                    })
                }
                item {
                    RoseActionButton("Revert", RoseColors.UltronCrimson, icon = Icons.Rounded.Restore, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                        onRunTermuxCommand(app.termuxBridge.revertSelfEditCommand())
                    })
                }
            }
        }
    }

    // Collapsible Memories, Learned Apps, Lessons & Security Log
    item(key = "sec-records") {
        RoseCollapsibleCard(
            title = "MEMORIES, APPS & SECURITY LOG",
            subtitle = "${memories.size} memories · ${learnedApps.size} apps · ${lessons.size} lessons",
            accent = RoseColors.UltronCrimson,
            expanded = expandedSection == "records",
            onToggle = { onToggleSection("records") }
        ) {
            Text("Saved Memories", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
            if (memories.isEmpty()) {
                Text("Say 'Remember ...' in Talk tab to save notes.", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                memories.take(10).forEach { m ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("• ${m.content}", color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(end = 6.dp))
                        RoseActionButton("", RoseColors.UltronCrimson, icon = Icons.Rounded.DeleteOutline, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { app.db.deleteMemory(m.id) }
                                onStatusNote("Deleted memory.")
                                onBumpTick()
                            }
                        })
                    }
                }
            }
            Text("Learned App Maps", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
            if (learnedApps.isEmpty()) {
                Text("Enable Accessibility and open apps to learn their layout.", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                learnedApps.take(8).forEach { a ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "• ${a.appLabel} (${a.visitCount}x): ${a.knownElements.take(4).joinToString()}",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        RoseActionButton("", RoseColors.UltronCrimson, icon = Icons.Rounded.DeleteOutline, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { app.db.deleteLearnedApp(a.packageName) }
                                onStatusNote("Removed learned map for ${a.appLabel}.")
                                onBumpTick()
                            }
                        })
                    }
                }
            }
            Text("Self-Improvement Lessons (${lessons.size})", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
            lessons.take(5).forEach { l ->
                Text("• ${l.problem} → ${l.improvement}", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            Text("Security Log (${secEvents.size})", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
            secEvents.take(6).forEach { s ->
                Text("• [${s.eventType}] ${s.detail}", color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
