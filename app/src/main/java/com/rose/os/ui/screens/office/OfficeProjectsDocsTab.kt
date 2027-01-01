package com.rose.os.ui.screens.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rose.os.RoseApplication
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OfficeProjectsDocsTab(
    app: RoseApplication,
    files: List<WorkspaceFileInfo>,
    isGuestLocked: Boolean,
    onPreviewFile: (String) -> Unit,
    onExportFile: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val workspaceRev by app.workspaceRevision.collectAsState()
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var newFolderName by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }
    var movingFile by remember { mutableStateOf<WorkspaceFileInfo?>(null) }
    var moveDest by remember { mutableStateOf("") }

    LaunchedEffect(workspaceRev, isGuestLocked) {
        folders = if (isGuestLocked) emptyList() else withContext(Dispatchers.IO) { app.workspaceStore.listFolders() }
    }

    val visibleFiles = remember(files, selectedFolder) {
        if (selectedFolder == null) files
        else files.filter { it.relativePath.startsWith("$selectedFolder/") }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isGuestLocked) {
            GlassCard(accent = RoseColors.UltronCrimson, modifier = Modifier.fillMaxWidth()) {
                RoseEmptyState(
                    icon = Icons.Rounded.FolderOpen,
                    title = "Workspace hidden in Guest Mode",
                    subtitle = "Unlock the Owner session to browse, create, organize, or export project documents.",
                    accent = RoseColors.UltronCrimson
                )
            }
            return@Column
        }

        // Create folder bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoseHudInput(
                value = newFolderName,
                onValueChange = { newFolderName = it },
                placeholder = "New folder (e.g. projects/ai-tools)",
                accent = RoseColors.Success,
                showClear = true,
                modifier = Modifier.weight(1f)
            )
            RoseActionButton(
                label = "Folder",
                accent = RoseColors.Success,
                icon = Icons.Rounded.CreateNewFolder,
                enabled = newFolderName.isNotBlank(),
                compact = true,
                onClick = {
                    val target = newFolderName.trim()
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { app.workspaceStore.mkdir(target) }
                        res.onSuccess { safe ->
                            statusText = "Created folder '$safe'."
                            newFolderName = ""
                            app.notifyWorkspaceChanged()
                        }.onFailure { e ->
                            statusText = e.message ?: "Failed to create folder."
                        }
                    }
                }
            )
        }

        if (!statusText.isNullOrBlank()) {
            Text(statusText!!, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                RoseChip("All (${files.size})", selectedFolder == null, RoseColors.Success) { selectedFolder = null }
            }
            items(folders, key = { it }) { folder ->
                RoseChip(folder, selectedFolder == folder, RoseColors.FridayCyan) {
                    selectedFolder = if (selectedFolder == folder) null else folder
                }
            }
        }

        if (visibleFiles.isEmpty()) {
            GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                RoseEmptyState(
                    icon = Icons.Rounded.FolderOpen,
                    title = "No files in this folder",
                    subtitle = "Ask ROSE to research a topic and save a report, or generate an HTML page to populate this workspace.",
                    accent = RoseColors.Success
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(visibleFiles, key = { it.relativePath }) { file ->
                    GlassCard(accent = RoseColors.Success, cornerRadius = 13.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    file.relativePath,
                                    color = RoseColors.TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Text(
                                    RoseFormatters.formatBytes(file.sizeBytes),
                                    color = RoseColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (file.isHtml) {
                                    RoseActionButton("Preview", RoseColors.FridayCyan, icon = Icons.Rounded.Visibility, compact = true, onClick = {
                                        onPreviewFile(file.relativePath)
                                    })
                                }
                                RoseActionButton("Move", RoseColors.JarvisGold, icon = Icons.AutoMirrored.Rounded.DriveFileMove, compact = true, onClick = {
                                    movingFile = file
                                    moveDest = file.relativePath
                                })
                                RoseActionButton("Export", RoseColors.Success, icon = Icons.Rounded.Download, compact = true, onClick = {
                                    onExportFile(file.relativePath)
                                })
                                RoseActionButton("Delete", RoseColors.UltronCrimson, icon = Icons.Rounded.DeleteOutline, variant = RoseButtonVariant.DANGER, compact = true, onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        if (app.workspaceStore.deleteFile(file.relativePath)) {
                                            app.notifyWorkspaceChanged()
                                        }
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }

    val targetMove = movingFile
    if (targetMove != null) {
        Dialog(onDismissRequest = { movingFile = null }) {
            GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("MOVE DOCUMENT", color = RoseColors.JarvisGold, style = MaterialTheme.typography.labelMedium)
                    Text(targetMove.relativePath, color = RoseColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    RoseHudInput(moveDest, { moveDest = it }, "Destination relative path", RoseColors.JarvisGold, showClear = true)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        RoseActionButton("Cancel", RoseColors.TextMuted, variant = RoseButtonVariant.GHOST, compact = true, onClick = { movingFile = null })
                        RoseActionButton("Move", RoseColors.JarvisGold, variant = RoseButtonVariant.PRIMARY, compact = true, enabled = moveDest.isNotBlank(), onClick = {
                            val src = targetMove.relativePath
                            val dst = moveDest.trim()
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { app.workspaceStore.moveFile(src, dst) }
                                res.onSuccess { info ->
                                    statusText = "Moved to '${info.relativePath}'."
                                    app.notifyWorkspaceChanged()
                                    movingFile = null
                                }.onFailure { e ->
                                    statusText = e.message ?: "Move failed."
                                }
                            }
                        })
                    }
                }
            }
        }
    }
}
