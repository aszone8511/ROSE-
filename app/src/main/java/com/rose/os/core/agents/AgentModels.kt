package com.rose.os.core.agents

enum class CoreAgentId(val nodeId: String) {
    ROSE("rose"),
    FRIDAY("friday"),
    JARVIS("jarvis"),
    ULTRON("ultron")
}

enum class AgentRuntimeState {
    IDLE,
    THINKING,
    EXECUTING,
    WAITING,
    ERROR,
    DONE
}

data class CoreAgentProfile(
    val id: CoreAgentId,
    val name: String,
    val roleTitle: String,
    val description: String,
    val accentHex: Long,
    val secondaryHex: Long,
    val personality: String
)

data class DepartmentSpec(
    val id: String,
    val name: String,
    val shortName: String,
    val primaryCore: CoreAgentId,
    val accentHex: Long,
    val description: String,
    val expectedHeadcount: Int,
    val keywords: Set<String>
)

data class SubAgentProfile(
    val id: String,
    val name: String,
    val role: String,
    val departmentId: String,
    val coreParent: CoreAgentId,
    val assignedTools: List<String> = emptyList(),
    val assignedSkills: List<String> = emptyList()
)

data class AgentNodeStatus(
    val agentId: String,
    val state: AgentRuntimeState = AgentRuntimeState.IDLE,
    val currentTask: String = "",
    val progress: Float = 0f,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

data class AgentFlowEvent(
    val id: Long,
    val fromNodeId: String,
    val toNodeId: String,
    val label: String,
    val state: AgentRuntimeState,
    val timestampMs: Long = System.currentTimeMillis()
)
