package com.rose.os.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.orchestrator.TaskPlan
import com.rose.os.core.orchestrator.TaskRunState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue

data class ChatEntry(
    val fromUser: Boolean,
    val title: String,
    val body: String,
    val badge: String? = null,
    val planSteps: List<String> = emptyList(),
    val traceMessages: List<AgentMessage> = emptyList(),
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null,
    val usedModelLabel: String? = null,
    val fallbackUsed: Boolean = false
)

/**
 * Rotation-safe ViewModel holding transient chat/task state, active coroutine job,
 * steering inbox, live DAG plan snapshot, and selected UI inspection targets.
 */
class RoseMainViewModel : ViewModel() {
    val chatEntries = mutableStateListOf<ChatEntry>()
    val steeringInbox = ConcurrentLinkedQueue<String>()

    var activeJob: Job? = null

    private val _activeTask = MutableStateFlow<TaskRunState?>(null)
    val activeTask: StateFlow<TaskRunState?> = _activeTask.asStateFlow()

    private val _activePlan = MutableStateFlow<TaskPlan?>(null)
    val activePlan: StateFlow<TaskPlan?> = _activePlan.asStateFlow()

    private val _selectedWorkspacePath = MutableStateFlow<String?>(null)
    val selectedWorkspacePath: StateFlow<String?> = _selectedWorkspacePath.asStateFlow()

    private val _selectedAgentInspector = MutableStateFlow<String?>(null)
    val selectedAgentInspector: StateFlow<String?> = _selectedAgentInspector.asStateFlow()

    fun setActiveTask(state: TaskRunState?) {
        _activeTask.value = state
    }

    fun setActivePlan(plan: TaskPlan?) {
        _activePlan.value = plan
    }

    fun selectWorkspacePath(path: String?) {
        _selectedWorkspacePath.value = path
    }

    fun selectAgentInspector(agentId: String?) {
        _selectedAgentInspector.value = agentId
    }

    fun cancelActiveJob() {
        activeJob?.cancel()
        activeJob = null
        steeringInbox.clear()
        _activeTask.value = null
    }

    override fun onCleared() {
        activeJob?.cancel()
        super.onCleared()
    }
}
