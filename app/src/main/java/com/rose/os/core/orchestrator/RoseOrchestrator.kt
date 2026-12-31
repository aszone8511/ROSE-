package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.security.PermissionPolicy
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile

data class RoutingDecision(
    val handler: CoreAgentId,
    val department: DepartmentSpec,
    val reason: String,
    val suggestedTool: String? = null,
    val requiredCapability: RoseCapability = RoseCapability.CHAT
)

data class VerificationEvidence(
    val kind: String,
    val detail: String
)

data class ExecutionOutcome(
    val toolName: String,
    val claimedSuccess: Boolean,
    val evidence: List<VerificationEvidence>,
    val outputSummary: String,
    val error: String? = null
)

data class UltronAuditResult(
    val approved: Boolean,
    val confidence: Float,
    val findings: List<String>,
    val summary: String
)

data class OrchestrationResult(
    val routedTo: CoreAgentId,
    val department: DepartmentSpec,
    val activeSubAgents: List<String>,
    val replyText: String,
    val planSteps: List<String>,
    val executionOutcome: ExecutionOutcome?,
    val ultronAudit: UltronAuditResult,
    val usedProvider: String? = null,
    val needsConfirmation: Boolean = false
)

interface ToolExecutor {
    suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome
}

class UltronVerifier {
    fun verify(outcome: ExecutionOutcome): UltronAuditResult {
        val findings = mutableListOf<String>()
        if (!outcome.error.isNullOrBlank()) {
            findings.add("Execution returned error: ${outcome.error}")
        }
        if (!outcome.claimedSuccess) {
            findings.add("Tool reported incomplete or failed execution.")
        }
        if (outcome.claimedSuccess && outcome.evidence.isEmpty()) {
            findings.add("Missing real verification evidence—cannot confirm completion just because a command claimed success.")
        }
        val approved = outcome.error.isNullOrBlank() && outcome.claimedSuccess && outcome.evidence.isNotEmpty()
        val summary = if (approved) {
            "ULTRON Approved: ${outcome.evidence.size} verified evidence item(s)."
        } else {
            "ULTRON Blocked/Rework: ${findings.joinToString("; ")}"
        }
        return UltronAuditResult(
            approved = approved,
            confidence = if (approved) 0.94f else 0.15f,
            findings = findings,
            summary = summary
        )
    }
}

class RoseOrchestrator(
    private val registry: RoseEcosystemRegistry,
    private val aiRouter: AiRouter,
    private val toolExecutor: ToolExecutor,
    private val permissionPolicy: PermissionPolicy = PermissionPolicy(),
    private val ultronVerifier: UltronVerifier = UltronVerifier(),
    private val selfImprovement: SelfImprovementEngine = SelfImprovementEngine(),
    private val conversationHistory: MutableList<ChatMessage> = mutableListOf()
) {
    fun classifyIntent(rawPrompt: String): RoutingDecision {
        val lower = rawPrompt.trim().lowercase()
        val dept = registry.suggestDepartmentForPrompt(rawPrompt)

        if (lower.contains("ultron") || lower.contains("audit") || lower.contains("verify all") || lower.contains("security check")) {
            return RoutingDecision(
                handler = CoreAgentId.ULTRON,
                department = registry.departmentById("finance_legal") ?: dept,
                reason = "Verification, security, or audit request",
                suggestedTool = "audit_integrations",
                requiredCapability = RoseCapability.CHAT
            )
        }

        if (lower.startsWith("open ") || lower.contains("launch ") || Regex("\\bopen\\s+[a-z0-9]").containsMatchIn(lower)) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Direct app launch fast-path",
                suggestedTool = "open_app",
                requiredCapability = RoseCapability.OPEN_APPS
            )
        }

        if (lower.contains("read screen") || lower.contains("what is on my screen") || lower.contains("inspect screen")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Screen inspection fast-path",
                suggestedTool = "read_screen",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower.contains("run termux") || lower.startsWith("termux:")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("engineering") ?: dept,
                reason = "Direct Termux execution",
                suggestedTool = "termux_run",
                requiredCapability = RoseCapability.SELF_EDIT_CODE
            )
        }

        if (lower.contains("plan") || lower.contains("research") || lower.contains("compare") ||
            lower.contains("design") || lower.contains("strategy") || lower.contains("framework") ||
            lower.contains("improve") || lower.contains("build") || lower.split(" ").size >= 10
        ) {
            return RoutingDecision(
                handler = CoreAgentId.JARVIS,
                department = dept,
                reason = "Multi-step reasoning or specialized department task",
                requiredCapability = if (lower.contains("install")) RoseCapability.INSTALL_EXTERNAL_TOOL else RoseCapability.CHAT
            )
        }

        return RoutingDecision(
            handler = CoreAgentId.FRIDAY,
            department = dept,
            reason = "Quick assistant response",
            requiredCapability = RoseCapability.CHAT
        )
    }

    suspend fun handleMessage(
        prompt: String,
        speaker: UserProfile,
        strongAuthConfirmed: Boolean = false
    ): OrchestrationResult {
        val decision = classifyIntent(prompt)
        registry.updateAgentState(
            CoreAgentId.ROSE.nodeId,
            AgentRuntimeState.THINKING,
            "Understanding request from ${speaker.displayName}",
            progress = 0.2f
        )

        if (!permissionPolicy.isAllowed(speaker, decision.requiredCapability)) {
            val blocked = UltronAuditResult(
                approved = false,
                confidence = 1f,
                findings = listOf("${speaker.role.label} lacks permission for ${decision.requiredCapability.label}"),
                summary = "ULTRON Denied: insufficient access level."
            )
            registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.ERROR, "Access denied", fromNodeId = CoreAgentId.ROSE.nodeId)
            return OrchestrationResult(
                routedTo = CoreAgentId.ULTRON,
                department = decision.department,
                activeSubAgents = emptyList(),
                replyText = "Access restricted. ${speaker.displayName} (${speaker.role.label}) does not have permission for ${decision.requiredCapability.label}.",
                planSteps = listOf("Permission check failed"),
                executionOutcome = null,
                ultronAudit = blocked
            )
        }

        if (permissionPolicy.requiresStrongAuth(decision.requiredCapability) && !strongAuthConfirmed) {
            val pendingAudit = UltronAuditResult(
                approved = false,
                confidence = 0.5f,
                findings = listOf("Owner biometric/PIN confirmation required for ${decision.requiredCapability.label}"),
                summary = "Awaiting strong authentication."
            )
            registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.WAITING, "Awaiting owner auth")
            return OrchestrationResult(
                routedTo = CoreAgentId.ULTRON,
                department = decision.department,
                activeSubAgents = emptyList(),
                replyText = "I need your fingerprint or screen-lock confirmation before running ${decision.requiredCapability.label}.",
                planSteps = listOf("Queue sensitive action", "Request owner biometric confirmation"),
                executionOutcome = null,
                ultronAudit = pendingAudit,
                needsConfirmation = true
            )
        }

        val assignedAgents = registry.subAgentsForDepartment(decision.department.id).take(3)
        registry.updateAgentState(
            decision.handler.nodeId,
            AgentRuntimeState.EXECUTING,
            decision.reason,
            progress = 0.4f,
            fromNodeId = CoreAgentId.ROSE.nodeId
        )
        assignedAgents.forEach { agent ->
            registry.updateAgentState(
                agent.id,
                AgentRuntimeState.EXECUTING,
                prompt.take(48),
                progress = 0.5f,
                fromNodeId = decision.handler.nodeId
            )
        }

        val planSteps = mutableListOf(
            "ROSE identified speaker: ${speaker.displayName} (${speaker.role.label})",
            "Routed to ${decision.handler.name} -> ${decision.department.shortName}"
        )

        val outcome: ExecutionOutcome? = if (decision.suggestedTool != null) {
            val args = extractToolArgs(decision.suggestedTool, prompt)
            planSteps.add("Executing device tool: ${decision.suggestedTool}")
            toolExecutor.execute(decision.suggestedTool, args)
        } else {
            null
        }

        val audit = if (outcome != null) {
            registry.updateAgentState(
                CoreAgentId.ULTRON.nodeId,
                AgentRuntimeState.THINKING,
                "Verifying ${outcome.toolName} evidence",
                progress = 0.8f,
                fromNodeId = decision.handler.nodeId
            )
            ultronVerifier.verify(outcome)
        } else {
            UltronAuditResult(
                approved = true,
                confidence = 0.85f,
                findings = emptyList(),
                summary = "ULTRON Verified: reasoning turn completed (no device mutation)."
            )
        }

        val reply: String
        var usedProvider: String? = null
        if (outcome != null) {
            if (audit.approved) {
                reply = "${outcome.outputSummary}\n\n${audit.summary}"
                registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.DONE, "Verified", 1f)
            } else {
                val fallbackHint = when (outcome.error) {
                    "MISSING_PERMISSION" -> "Guide user to grant the required Android permission or fallback to Termux:API."
                    "APP_NOT_FOUND" -> "Inspect installed launcher labels via fuzzy match or ask user for the exact app name."
                    else -> "Investigate root cause and test an alternative tool or API."
                }
                selfImprovement.recordFailure(prompt, outcome.error ?: outcome.outputSummary, fallbackHint)
                planSteps.add("Recorded lesson for self-improvement: $fallbackHint")
                reply = "Action not verified: ${outcome.outputSummary}\n\n${audit.summary}\nNext step: $fallbackHint"
                registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.ERROR, "Audit blocked", 0.3f)
            }
        } else {
            val hints = selfImprovement.buildPromptHints()
            val sysPrompt = buildString {
                append("You are ${decision.handler.name}, part of ROSE OS—a personal AI operating system on Android. ")
                append("Department focus: ${decision.department.name} (${decision.department.description}). ")
                append(permissionPolicy.stylePromptFor(speaker))
                append(" Be honest: never claim you executed a phone action or installed a tool unless verified tool output confirms it.")
                if (hints.isNotBlank()) {
                    append("\n").append(hints)
                }
            }
            val messages = (conversationHistory.takeLast(8) + ChatMessage("user", prompt))
            val aiResult = aiRouter.complete(messages, systemPrompt = sysPrompt)
            usedProvider = aiResult.providerId
            reply = if (aiResult.success) {
                conversationHistory.add(ChatMessage("user", prompt))
                conversationHistory.add(ChatMessage("assistant", aiResult.text))
                planSteps.add("AI reasoning complete via ${aiResult.providerId}")
                aiResult.text
            } else {
                planSteps.add("AI provider unavailable: ${aiResult.error}")
                selfImprovement.recordFailure(prompt, aiResult.error ?: "AI unavailable", "Configure a free OpenRouter/Gemini/Groq key or run local Ollama in Termux.")
                aiResult.text
            }
            registry.updateAgentState(
                CoreAgentId.ULTRON.nodeId,
                if (aiResult.success) AgentRuntimeState.DONE else AgentRuntimeState.WAITING,
                if (aiResult.success) "Response reviewed" else "Provider setup needed",
                1f,
                fromNodeId = decision.handler.nodeId
            )
        }

        assignedAgents.forEach { agent ->
            registry.updateAgentState(
                agent.id,
                if (audit.approved) AgentRuntimeState.DONE else AgentRuntimeState.ERROR,
                if (audit.approved) "Completed" else "Needs rework",
                if (audit.approved) 1f else 0.3f,
                fromNodeId = CoreAgentId.ULTRON.nodeId
            )
        }
        registry.updateAgentState(
            CoreAgentId.ROSE.nodeId,
            AgentRuntimeState.DONE,
            "Reply ready",
            progress = 1f,
            fromNodeId = CoreAgentId.ULTRON.nodeId
        )

        return OrchestrationResult(
            routedTo = decision.handler,
            department = decision.department,
            activeSubAgents = assignedAgents.map { it.name },
            replyText = reply,
            planSteps = planSteps,
            executionOutcome = outcome,
            ultronAudit = audit,
            usedProvider = usedProvider
        )
    }

    private fun extractToolArgs(tool: String, prompt: String): Map<String, String> = when (tool) {
        "open_app" -> {
            val cleaned = prompt
                .replace(Regex("(?i)^.*?(open|launch)\\s+"), "")
                .replace(Regex("(?i)\\s+(right now|now|please|app)$"), "")
                .trim()
            mapOf("app_query" to cleaned)
        }
        "termux_run" -> mapOf("command" to prompt.substringAfter(":").trim())
        else -> mapOf("query" to prompt)
    }
}
