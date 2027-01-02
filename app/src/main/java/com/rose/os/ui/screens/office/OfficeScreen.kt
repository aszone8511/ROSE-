package com.rose.os.ui.screens.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.RoseApplication
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.orchestrator.TaskPlan
import com.rose.os.platform.workspace.WorkspaceFileInfo
import com.rose.os.ui.components.RoseSegmentedBar
import com.rose.os.ui.theme.RoseColors

private enum class OfficeSection(val label: String) {
    PULSE("Pulse"),
    DOCS("Docs"),
    TASKS("Tasks"),
    ROSTER("Roster")
}

/**
 * Enterprise-grade AI Operations Workspace replacing the toy Blueprint "Demo Flow" screen.
 * Surfaces strictly real system telemetry: live AgentMessages, workspace files/folders,
 * active TaskPlan DAG nodes, and specialist model bindings.
 */
@Composable
fun OfficeScreen(
    app: RoseApplication,
    activePlan: TaskPlan?,
    workspaceFiles: List<WorkspaceFileInfo>,
    isBusy: Boolean,
    isGuestLocked: Boolean,
    onCancelTask: () -> Unit,
    onOpenStudioModels: () -> Unit,
    onPreviewFile: (String) -> Unit,
    onExportFile: (String) -> Unit,
    onDispatchDeptTask: (DepartmentSpec) -> Unit,
    onOpenEvolutionLab: (() -> Unit)? = null
) {
    var section by remember { mutableStateOf(OfficeSection.PULSE) }
    val messages by app.messageBus.messagesFlow.collectAsState()
    val accounts by app.modelRegistry.accountsFlow.collectAsState()
    val agentConfigs by app.modelRegistry.agentConfigsFlow.collectAsState()
    val routingLogs by app.modelRegistry.routingLogsFlow.collectAsState()

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(
                "ROSE OPERATIONS WORKSPACE",
                color = RoseColors.FridayCyan,
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp)
            )
            Text(
                "Live task execution, documents, and specialist model routing",
                color = RoseColors.TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        RoseSegmentedBar(
            items = OfficeSection.entries,
            selectedItem = section,
            labelFor = { it.label },
            accentFor = {
                when (it) {
                    OfficeSection.PULSE -> RoseColors.FridayCyan
                    OfficeSection.DOCS -> RoseColors.Success
                    OfficeSection.TASKS -> RoseColors.JarvisGold
                    OfficeSection.ROSTER -> RoseColors.NeuralViolet
                }
            },
            onSelect = { section = it }
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                OfficeSection.PULSE -> OfficeOpsPulseTab(
                    app = app,
                    messages = messages,
                    connectedAccounts = accounts.count { it.enabled && it.lastHealthStatus != "NO_KEY" },
                    fallbackCount = routingLogs.count { it.isFallback },
                    docCount = if (isGuestLocked) 0 else workspaceFiles.size,
                    activeTaskRunning = isBusy,
                    onOpenEvolutionLab = onOpenEvolutionLab
                )

                OfficeSection.DOCS -> OfficeProjectsDocsTab(
                    app = app,
                    files = if (isGuestLocked) emptyList() else workspaceFiles,
                    isGuestLocked = isGuestLocked,
                    onPreviewFile = onPreviewFile,
                    onExportFile = onExportFile
                )

                OfficeSection.TASKS -> OfficeTasksTab(
                    activePlan = activePlan,
                    messages = messages,
                    isBusy = isBusy,
                    onCancelTask = onCancelTask
                )

                OfficeSection.ROSTER -> OfficeRosterTab(
                    registry = app.registry,
                    agentConfigs = agentConfigs,
                    routingLogs = routingLogs,
                    onOpenStudioModels = onOpenStudioModels,
                    onDispatchDeptTask = onDispatchDeptTask
                )
            }
        }
    }
}
