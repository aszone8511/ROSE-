package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.communication.RoseResponseComposer
import com.rose.os.core.memory.EpisodeRecord
import com.rose.os.core.memory.EpisodeRepository
import com.rose.os.core.memory.ErrorClass
import com.rose.os.core.memory.RouteMode
import com.rose.os.core.memory.TaskClass
import com.rose.os.core.security.PermissionPolicy
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.core.skills.ReplayStatus
import com.rose.os.core.skills.SkillReplayEngine
import com.rose.os.core.workspace.ExtractedWorkspaceFile
import com.rose.os.core.workspace.WorkspaceFileExtractor
import org.json.JSONObject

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

interface ContextMemoryProvider {
    fun topMemories(limit: Int = 5): List<String> = emptyList()
    fun learnedAppSummaries(limit: Int = 5): List<String> = emptyList()
    fun activeSkillSummaries(limit: Int = 4): List<String> = emptyList()
}

data class OrchestrationResult(
    val routedTo: CoreAgentId,
    val department: DepartmentSpec,
    val activeSubAgents: List<String>,
    val replyText: String,
    val planSteps: List<String>,
    val executionOutcome: ExecutionOutcome?,
    val ultronAudit: UltronAuditResult,
    val usedProvider: String? = null,
    val needsConfirmation: Boolean = false,
    val pendingPrompt: String? = null,
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null,
    val traceMessages: List<AgentMessage> = emptyList(),
    val taskPlan: TaskPlan? = null,
    val usedModelLabel: String? = null,
    val fallbackUsed: Boolean = false,
    val tokensUsed: Int = 0,
    val routeMode: RouteMode = RouteMode.SYS2_SIMPLE,
    val taskClass: TaskClass = TaskClass.GENERAL_CHAT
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
    private val conversationHistory: MutableList<ChatMessage> = mutableListOf(),
    private val contextMemoryProvider: ContextMemoryProvider = object : ContextMemoryProvider {},
    private val enableAgenticLoop: Boolean = true,
    private val modelRegistry: ModelRegistry? = null,
    private val messageBus: AgentMessageBus? = null,
    private val evidenceVerifier: IndependentEvidenceVerifier = object : IndependentEvidenceVerifier {},
    private val defaultModelsProvider: () -> Map<String, String> = { emptyMap() },
    private val enableMultiAgentDag: Boolean = true,
    private val episodeRepo: EpisodeRepository? = null,
    private val cognitiveRouter: CognitiveRouter? = null,
    private val skillReplayEngine: SkillReplayEngine? = null,
    private val isGuestLockedProvider: () -> Boolean = { false },
    private val activePromptVariantProvider: (String) -> String? = { null }
) {
    fun seedConversationHistory(messages: List<ChatMessage>) {
        synchronized(conversationHistory) {
            conversationHistory.clear()
            conversationHistory.addAll(messages.takeLast(16))
        }
    }

    private fun appendHistory(userText: String, assistantText: String) {
        synchronized(conversationHistory) {
            conversationHistory.add(ChatMessage("user", userText))
            conversationHistory.add(ChatMessage("assistant", assistantText))
            while (conversationHistory.size > 24) {
                conversationHistory.removeAt(0)
            }
        }
    }

    private fun snapshotHistory(limit: Int = 8): List<ChatMessage> =
        synchronized(conversationHistory) { conversationHistory.takeLast(limit) }
    fun classifyIntent(rawPrompt: String): RoutingDecision {
        val lower = rawPrompt.trim().lowercase()
        val dept = registry.suggestDepartmentForPrompt(rawPrompt)

        if (lower.contains("ultron") || lower.contains("audit all") || lower.contains("audit integrations") || lower.contains("verify all") || lower.contains("security check")) {
            return RoutingDecision(
                handler = CoreAgentId.ULTRON,
                department = registry.departmentById("finance_legal") ?: dept,
                reason = "Verification, security, or audit request",
                suggestedTool = "audit_integrations",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("show preview") || lower.contains("preview it") || lower.contains("open preview") ||
            lower.contains("show the preview") || lower.contains("preview page") || lower.contains("preview my page") ||
            lower.contains("show me the landing page") || lower.contains("open the landing page")
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("design") ?: dept,
                reason = "Open live HTML preview",
                suggestedTool = "preview_html",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("list files") || lower.contains("my files") || lower.contains("workspace files") || lower.contains("saved files")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "List saved ROSE workspace files",
                suggestedTool = "file_list",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.startsWith("copy ") || lower.startsWith("copy to clipboard ")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Write text to clipboard",
                suggestedTool = "clipboard_write",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("proactive brief") || lower.contains("daily brief") || lower.contains("morning brief")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Generate proactive brief",
                suggestedTool = "proactive_brief",
                requiredCapability = RoseCapability.CHAT
            )
        }

        if (lower.startsWith("find github") || lower.startsWith("search github")) {
            return RoutingDecision(
                handler = CoreAgentId.JARVIS,
                department = registry.departmentById("research") ?: dept,
                reason = "Live GitHub repository search",
                suggestedTool = "github_search",
                requiredCapability = RoseCapability.WEB_RESEARCH
            )
        }

        if ((lower.startsWith("tap ") || lower.startsWith("click ") || lower.startsWith("press ")) &&
            !lower.contains("back") && !lower.contains("home")
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Screen tap action",
                suggestedTool = "tap_element",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower.contains("scroll up") || lower.contains("scroll back") || lower.contains("scroll previous")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Screen scroll back action",
                suggestedTool = "scroll_back",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower.contains("scroll down") || lower.contains("scroll forward") || lower == "scroll") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Screen scroll action",
                suggestedTool = "scroll_screen",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower.startsWith("type ") || lower.startsWith("write into ")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Type into focused input",
                suggestedTool = "type_text",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower == "go back" || lower == "press back" || lower == "tap back" || lower == "back") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Global Back gesture",
                suggestedTool = "press_back",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower == "go home" || lower == "press home" || lower == "tap home" || lower == "home screen") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Global Home gesture",
                suggestedTool = "press_home",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        val isMultiStepOrQuestion = lower.contains(" and ") || lower.contains(" then ") ||
            lower.startsWith("how ") || lower.startsWith("why ") || lower.startsWith("what ") ||
            lower.contains("?") || lower.split(Regex("\\s+")).size > 6
        if (!isMultiStepOrQuestion && (
                lower.startsWith("open ") && !lower.startsWith("open source") && !lower.startsWith("open ai") ||
                    lower.startsWith("launch ") ||
                    Regex("^(?:please\\s+|hey\\s+rose[,\\s]+)?(?:open|launch)\\s+[a-z0-9]").containsMatchIn(lower)
                )
        ) {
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

        if (lower.contains("visually") && lower.contains("screen") ||
            lower.contains("screenshot") && (lower.contains("analyze") || lower.contains("describe") || lower.contains("explain"))
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "On-demand visual screen analysis",
                suggestedTool = "screen_screenshot",
                requiredCapability = RoseCapability.CAMERA_VISION
            )
        }

        if (Regex("^(?:please\\s+)?(?:pause|play|resume|skip|next\\s+track|previous\\s+track|stop\\s+music)\\b").containsMatchIn(lower) &&
            !lower.contains(" and ") && lower.split(Regex("\\s+")).size <= 5
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Media playback control",
                suggestedTool = "media_control",
                requiredCapability = RoseCapability.OPEN_APPS
            )
        }

        if (lower.contains("volume") && Regex("\\b\\d{1,3}\\b").containsMatchIn(lower) &&
            (lower.contains("set") || lower.contains("turn") || lower.contains("change"))
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Set device volume",
                suggestedTool = "volume_set",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("brightness") &&
            (Regex("\\b\\d{1,3}\\b").containsMatchIn(lower) || lower.contains("down") || lower.contains("up") || lower.contains("low") || lower.contains("high") || lower.contains("max"))
        ) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Set screen brightness",
                suggestedTool = "brightness_set",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("downloads") && (lower.contains("find") || lower.contains("search") || lower.contains("list") || lower.contains("show"))) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Search Downloads folder",
                suggestedTool = "downloads_search",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (Regex("^swipe\\s+(up|down|left|right)\\b").containsMatchIn(lower)) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Swipe gesture",
                suggestedTool = "swipe_screen",
                requiredCapability = RoseCapability.SCREEN_CONTROL
            )
        }

        if (lower.contains("notification") && (lower.contains("read") || lower.contains("check") || lower.contains("show") || lower.contains("my"))) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Read recent notifications",
                suggestedTool = "notifications_read",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("read clipboard") || lower.contains("what did i copy") || lower == "clipboard") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("automation") ?: dept,
                reason = "Read device clipboard",
                suggestedTool = "clipboard_read",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.startsWith("remember ") || lower.startsWith("save note ") || lower.startsWith("note:")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Save long-term memory",
                suggestedTool = "remember_fact",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("what do you remember") || lower.contains("my memories") || lower.contains("show memory") || lower.contains("my notes")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Recall long-term memories",
                suggestedTool = "recall_memory",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower.contains("battery") || lower.contains("storage") || lower.contains("device status") || lower == "status" || lower == "show my status") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Device & ROSE telemetry status",
                suggestedTool = "device_status",
                requiredCapability = RoseCapability.CHAT
            )
        }

        if (lower.contains("what time") || lower.contains("current time") || lower.contains("what date") || lower.contains("today's date") || lower == "time" || lower == "date") {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Local clock & date",
                suggestedTool = "time_date",
                requiredCapability = RoseCapability.CHAT
            )
        }

        if (lower.contains("learned apps") || lower.contains("which apps have you learned")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Inspect learned app UI maps",
                suggestedTool = "learned_apps",
                requiredCapability = RoseCapability.SYSTEM_FILES
            )
        }

        if (lower == "help" || lower == "what can you do" || lower.contains("offline commands")) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("memory_admin") ?: dept,
                reason = "Show built-in capabilities",
                suggestedTool = "help",
                requiredCapability = RoseCapability.CHAT
            )
        }

        if (SafeMathEvaluator.evaluate(rawPrompt) != null && Regex("[+\\-*/×÷]").containsMatchIn(rawPrompt)) {
            return RoutingDecision(
                handler = CoreAgentId.FRIDAY,
                department = registry.departmentById("engineering") ?: dept,
                reason = "Offline arithmetic calculation",
                suggestedTool = "calculate",
                requiredCapability = RoseCapability.CHAT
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

        val wantsInstallAction = !lower.startsWith("how ") && !lower.startsWith("why ") && !lower.startsWith("what ") &&
            Regex("\\binstall\\s+(this|the|repo|plugin|mcp|skill|extension|package|tool)\\b").containsMatchIn(lower)
        if (lower.contains("plan") || lower.contains("research") || lower.contains("compare") ||
            lower.contains("design") || lower.contains("strategy") || lower.contains("framework") ||
            lower.contains("improve") || lower.contains("build") || lower.contains("create") ||
            lower.contains("landing") || lower.contains("website") || lower.contains("html") ||
            lower.contains(" and ") || lower.contains(" then ") ||
            lower.split(" ").size >= 10
        ) {
            return RoutingDecision(
                handler = CoreAgentId.JARVIS,
                department = dept,
                reason = "Multi-step reasoning or specialized department task",
                requiredCapability = if (wantsInstallAction) RoseCapability.INSTALL_EXTERNAL_TOOL else RoseCapability.CHAT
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
        strongAuthConfirmed: Boolean = false,
        preferredCore: CoreAgentId? = null,
        drainSteering: () -> List<String> = { emptyList() },
        onProgress: (TaskRunStep) -> Unit = {},
        onPlanCreated: (TaskPlan) -> Unit = {}
    ): OrchestrationResult {
        val startedAtMs = System.currentTimeMillis()
        val isGuestSession = isGuestLockedProvider() || !permissionPolicy.isAllowed(speaker, RoseCapability.SYSTEM_FILES)
        val rawDecision = classifyIntent(prompt)
        val router = cognitiveRouter ?: CognitiveRouter()
        val cogRoute = router.route(prompt, rawDecision, preferredCore, isGuestLocked = isGuestSession)
        var repairedFromSys1 = false

        val decision = if (preferredCore != null && rawDecision.suggestedTool == null) {
            rawDecision.copy(handler = preferredCore)
        } else {
            rawDecision
        }

        // System-1 CompiledSkill replay (0 LLM tokens) — falls back cleanly to System-2 on UI drift
        if (cogRoute.depth == CognitiveDepth.SYS1_SKILL && skillReplayEngine != null && cogRoute.skillMatch != null) {
            val match = cogRoute.skillMatch
            onProgress(TaskRunStep("sys1-skill", "Running skill: ${match.skill.name}", TaskStepStatus.RUNNING, "0 tokens"))
            val replayOut = skillReplayEngine.replay(
                skill = match.skill,
                slotBindings = match.slotBindings,
                speaker = speaker,
                isGuestLocked = isGuestSession,
                biometricApproved = strongAuthConfirmed
            )
            if (replayOut.status == ReplayStatus.SUCCEEDED) {
                val reply = RoseResponseComposer.composeUserReply(replayOut.reason)
                recordEpisodeSafe(
                    taskId = "skill-${startedAtMs}",
                    goal = prompt,
                    taskClass = TaskClass.AUTOMATION,
                    routeMode = RouteMode.SYS1_SKILL,
                    skillId = match.skill.skillId,
                    promptVariantId = null,
                    agentModelMap = emptyMap(),
                    outcomeStatus = "VERIFIED",
                    errorClass = ErrorClass.NONE,
                    errorDetail = "",
                    repairedFromSys1 = false,
                    predictedConf = cogRoute.predictedConf,
                    verifiedScore = 1f,
                    tokensEst = 0,
                    latencyMs = System.currentTimeMillis() - startedAtMs,
                    isGuest = isGuestSession
                )
                onProgress(TaskRunStep("sys1-skill", "✓ ${match.skill.name}", TaskStepStatus.DONE, "0 tokens"))
                return OrchestrationResult(
                    routedTo = CoreAgentId.FRIDAY,
                    department = registry.departmentById("automation") ?: decision.department,
                    activeSubAgents = emptyList(),
                    replyText = reply,
                    planSteps = listOf("Matched compiled skill '${match.skill.name}'", "Executed ${replayOut.executedSteps}/${replayOut.totalSteps} steps (0 LLM tokens)"),
                    executionOutcome = ExecutionOutcome("compiled_skill:${match.skill.skillId}", true, listOf(VerificationEvidence("skill_id", match.skill.skillId)), replayOut.reason),
                    ultronAudit = UltronAuditResult(true, 0.96f, emptyList(), "Verified compiled skill replay."),
                    usedProvider = "system1_skill",
                    tokensUsed = 0,
                    routeMode = RouteMode.SYS1_SKILL,
                    taskClass = TaskClass.AUTOMATION
                )
            } else if (replayOut.requiresBiometric) {
                return OrchestrationResult(
                    routedTo = CoreAgentId.ULTRON,
                    department = decision.department,
                    activeSubAgents = emptyList(),
                    replyText = replayOut.reason,
                    planSteps = listOf("Skill requires owner biometric confirmation"),
                    executionOutcome = null,
                    ultronAudit = UltronAuditResult(false, 0.5f, listOf(replayOut.reason), "Awaiting biometric confirmation"),
                    needsConfirmation = true,
                    pendingPrompt = prompt,
                    routeMode = RouteMode.SYS1_SKILL,
                    taskClass = TaskClass.AUTOMATION
                )
            } else if (replayOut.fallbackToSystem2) {
                repairedFromSys1 = true
                onProgress(TaskRunStep("sys1-skill", "Skill drifted — switching to System-2", TaskStepStatus.STEER, replayOut.reason.take(90)))
            }
        }

        onProgress(
            TaskRunStep(
                id = "route",
                label = "ROSE routed to ${decision.handler.name}",
                status = TaskStepStatus.DONE,
                detail = decision.department.shortName
            )
        )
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
                needsConfirmation = true,
                pendingPrompt = prompt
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

        var savedFiles = mutableListOf<String>()
        var previewPath: String? = null
        val outcome: ExecutionOutcome? = if (decision.suggestedTool != null) {
            val args = extractToolArgs(decision.suggestedTool, prompt)
            planSteps.add("Executing device tool: ${decision.suggestedTool}")
            onProgress(
                TaskRunStep(
                    id = "tool-${decision.suggestedTool}",
                    label = "Running ${decision.suggestedTool}",
                    status = TaskStepStatus.RUNNING,
                    detail = decision.reason
                )
            )
            val res = toolExecutor.execute(decision.suggestedTool, args)
            if (decision.suggestedTool == "preview_html" && res.claimedSuccess) {
                previewPath = res.evidence.firstOrNull { it.kind == "preview_path" }?.detail
            }
            onProgress(
                TaskRunStep(
                    id = "tool-${decision.suggestedTool}",
                    label = if (res.claimedSuccess) "✓ ${decision.suggestedTool} done" else "⚠ ${decision.suggestedTool} failed",
                    status = if (res.claimedSuccess) TaskStepStatus.DONE else TaskStepStatus.FAILED,
                    detail = res.outputSummary.take(100)
                )
            )
            res
        } else {
            null
        }

        var audit = if (outcome != null) {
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
        var finalOutcome: ExecutionOutcome? = outcome

        if (outcome != null) {
            if (audit.approved) {
                reply = com.rose.os.core.communication.RoseResponseComposer.composeToolReply(
                    toolName = outcome.toolName,
                    outputSummary = outcome.outputSummary,
                    audit = audit,
                    errorCode = outcome.error
                )
                registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.DONE, "Verified", 1f)
            } else {
                val fallbackHint = when (outcome.error) {
                    "MISSING_PERMISSION" -> "Guide user to grant the required Android permission or fallback to Termux:API."
                    "APP_NOT_FOUND" -> "Inspect installed launcher labels via fuzzy match or ask user for the exact app name."
                    else -> "Investigate root cause and test an alternative tool or API."
                }
                if (!isGuestSession && permissionPolicy.isAllowed(speaker, RoseCapability.SYSTEM_FILES)) {
                    selfImprovement.recordFailure(prompt, outcome.error ?: outcome.outputSummary, fallbackHint)
                    planSteps.add("Recorded lesson for self-improvement: $fallbackHint")
                }
                reply = com.rose.os.core.communication.RoseResponseComposer.composeToolReply(
                    toolName = outcome.toolName,
                    outputSummary = outcome.outputSummary,
                    audit = audit,
                    errorCode = outcome.error
                )
                registry.updateAgentState(CoreAgentId.ULTRON.nodeId, AgentRuntimeState.ERROR, "Audit blocked", 0.3f)
            }
        } else {
            val canReadPrivateContext = !isGuestSession && permissionPolicy.isAllowed(speaker, RoseCapability.SYSTEM_FILES)
            val activeVariantId = activePromptVariantProvider(cogRoute.taskClass.id)
            // Bound legacy lessons prompt injection once prompt_variants is active (max 3 lessons, else default)
            val hints = if (canReadPrivateContext) {
                if (activeVariantId != null) selfImprovement.buildPromptHints(limit = 3)
                else selfImprovement.buildPromptHints()
            } else ""
            val memories = if (canReadPrivateContext) contextMemoryProvider.topMemories(5).filter { it.isNotBlank() } else emptyList()
            val learnedApps = if (canReadPrivateContext) contextMemoryProvider.learnedAppSummaries(5).filter { it.isNotBlank() } else emptyList()
            val activeSkills = if (canReadPrivateContext) contextMemoryProvider.activeSkillSummaries(4).filter { it.isNotBlank() } else emptyList()
            val sysPrompt = buildString {
                append("You are ${decision.handler.name}, part of ROSE OS—a personal AI operating system on Android. ")
                append("Department focus: ${decision.department.name} (${decision.department.description}). ")
                append(permissionPolicy.stylePromptFor(speaker))
                append(" Respond directly, practically, and concisely without unnecessary lecturing. Be honest: never claim you executed a phone action or created a file unless verified tool output confirms it.")
                if (memories.isNotEmpty()) {
                    append("\nSaved user memories & preferences:\n")
                    memories.forEach { append("- ").append(it).append('\n') }
                }
                if (learnedApps.isNotEmpty()) {
                    append("\nKnown installed app structures:\n")
                    learnedApps.forEach { append("- ").append(it).append('\n') }
                }
                if (activeSkills.isNotEmpty()) {
                    append("\nActive ROSE skills:\n")
                    activeSkills.forEach { append("- ").append(it).append('\n') }
                }
                if (hints.isNotBlank()) {
                    append("\n").append(hints)
                }
            }

            val usedModelLabelRef = arrayOfNulls<String>(1)
            val fallbackUsedRef = booleanArrayOf(false)
            val tokensUsedRef = intArrayOf(0)
            val agentModelMap = linkedMapOf<String, String>()
            val taskId = "task-${System.currentTimeMillis()}"
            var executedPlan: TaskPlan? = null
            var errorClass: ErrorClass = ErrorClass.NONE

            val canUseDag = enableMultiAgentDag &&
                (cogRoute.depth == CognitiveDepth.SYS2_STP_DAG || cogRoute.depth == CognitiveDepth.SYS2_CRITIQUE_REVISE) &&
                modelRegistry != null &&
                messageBus != null &&
                modelRegistry.resolveCandidates("planner", defaultModelByAccount = defaultModelsProvider()).isNotEmpty()

            if (canUseDag) {
                val executor = MultiAgentPlanExecutor(
                    modelRegistry = modelRegistry!!,
                    messageBus = messageBus!!,
                    registry = registry,
                    toolExecutor = toolExecutor,
                    ultronVerifier = ultronVerifier,
                    evidenceVerifier = evidenceVerifier,
                    toolGuard = { toolName ->
                        val cap = permissionPolicy.capabilityForTool(toolName)
                        when {
                            !permissionPolicy.isAllowed(speaker, cap) ->
                                "Access restricted: ${speaker.displayName} (${speaker.role.label}) lacks permission for ${cap.label} ($toolName)."
                            permissionPolicy.requiresStrongAuth(cap) && !strongAuthConfirmed ->
                                "Owner confirmation required before running $toolName (${cap.label})."
                            else -> null
                        }
                    }
                )
                onProgress(TaskRunStep("dag-plan", "Planning multi-step execution", TaskStepStatus.RUNNING, "Planner"))
                val planRes = executor.createPlan(
                    taskId = taskId,
                    goal = prompt,
                    contextHints = sysPrompt.take(2400),
                    defaultModels = defaultModelsProvider()
                )
                val plan = planRes.getOrNull()
                if (plan != null) {
                    onPlanCreated(plan)
                    planSteps.add("Created ${plan.nodes.size}-step execution plan")
                    val execRes = executor.execute(
                        initialPlan = plan,
                        drainSteering = drainSteering,
                        onProgress = onProgress,
                        defaultModels = defaultModelsProvider()
                    )
                    executedPlan = execRes.plan
                    onPlanCreated(execRes.plan)
                    savedFiles.addAll(execRes.savedFiles)
                    if (execRes.previewHtmlPath != null) previewPath = execRes.previewHtmlPath
                    finalOutcome = execRes.outcomes.lastOrNull()
                    audit = UltronAuditResult(
                        approved = execRes.success,
                        confidence = if (execRes.success) 0.94f else 0.35f,
                        findings = if (execRes.success) emptyList() else listOf(execRes.finalSummary),
                        summary = if (execRes.success) "Verified ${execRes.verifiedCount}/${execRes.plan.nodes.size} steps" else "Stopped before completion"
                    )
                    execRes.routingEvents.forEach { ev ->
                        agentModelMap[ev.agentId] = ev.actualModel?.takeIf { it.isNotBlank() } ?: ev.usedTarget
                    }
                    tokensUsedRef[0] = execRes.totalTokens
                    errorClass = execRes.errorClass
                    val lastEv = execRes.routingEvents.lastOrNull() ?: modelRegistry.lastEventForAgent("planner")
                    usedModelLabelRef[0] = lastEv?.actualModel?.takeIf { it.isNotBlank() } ?: lastEv?.usedTarget
                    usedProvider = lastEv?.usedTarget?.substringBefore(':')
                    fallbackUsedRef[0] = execRes.routingEvents.any { it.isFallback }

                    var draftSummary = execRes.finalSummary
                    if (execRes.success && cogRoute.depth == CognitiveDepth.SYS2_CRITIQUE_REVISE) {
                        val prVerifier = ProcessRewardVerifier(evidenceVerifier, modelRegistry)
                        val (passedCritique, critiqueNote) = prVerifier.critiqueFinalTextIfBudgeted(
                            taskId = taskId,
                            goal = prompt,
                            draftAnswer = draftSummary,
                            allowLlmBudget = { messageBus.tryConsumeLlmBudget(taskId) },
                            defaultModels = defaultModelsProvider()
                        )
                        if (!passedCritique && critiqueNote.isNotBlank()) {
                            planSteps.add("Verifier flagged revision note: ${critiqueNote.take(120)}")
                            draftSummary = "$draftSummary\n\n(Verification note: $critiqueNote)"
                        }
                    }
                    val composed = RoseResponseComposer.composeUserReply(draftSummary)
                    if (execRes.success && canReadPrivateContext) appendHistory(prompt, composed)
                    reply = composed
                } else {
                    // Graceful fallback to standard AgenticToolLoop if planner output wasn't valid DAG JSON
                    planSteps.add("Planner fell back to direct tool loop")
                    val loop = AgenticToolLoop(
                        aiRouter = aiRouter,
                        toolExecutor = toolExecutor,
                        registry = registry,
                        ultronVerifier = ultronVerifier,
                        maxRounds = 4,
                        toolGuard = { toolName ->
                            val cap = permissionPolicy.capabilityForTool(toolName)
                            when {
                                !permissionPolicy.isAllowed(speaker, cap) ->
                                    "Access restricted: ${speaker.displayName} (${speaker.role.label}) lacks permission for ${cap.label} ($toolName)."
                                permissionPolicy.requiresStrongAuth(cap) && !strongAuthConfirmed ->
                                    "Strong owner authentication required before running $toolName (${cap.label}). Run it directly via a confirmed command."
                                else -> null
                            }
                        },
                        modelRegistry = modelRegistry,
                        taskId = taskId,
                        specialistAgentId = "planner"
                    )
                    val loopResult = loop.run(
                        userPrompt = prompt,
                        core = decision.handler,
                        department = decision.department,
                        systemPrompt = sysPrompt,
                        history = if (canReadPrivateContext) snapshotHistory(8) else emptyList(),
                        drainSteering = drainSteering,
                        onProgress = onProgress
                    )
                    usedProvider = loopResult.usedProvider
                    usedModelLabelRef[0] = loopResult.usedModel ?: loopResult.usedProvider
                    tokensUsedRef[0] = loopResult.totalTokens
                    if (!loopResult.usedModel.isNullOrBlank()) agentModelMap["planner"] = loopResult.usedModel
                    planSteps.addAll(loopResult.planSteps)
                    audit = loopResult.lastAudit
                    finalOutcome = loopResult.toolOutcomes.lastOrNull()
                    if (!loopResult.success) {
                        errorClass = ProcessRewardVerifier.classifyError(finalOutcome?.error, loopResult.lastAudit.summary)
                    }
                    loopResult.toolOutcomes.forEach { out ->
                        if (out.toolName == "file_write" && out.claimedSuccess) {
                            out.evidence.firstOrNull { it.kind == "file_path" }?.detail?.let { path ->
                                savedFiles.add(path)
                                if (path.endsWith(".html", true) || path.endsWith(".htm", true)) previewPath = path
                            }
                        }
                        if (out.toolName == "preview_html" && out.claimedSuccess) {
                            out.evidence.firstOrNull { it.kind == "preview_path" }?.detail?.let { previewPath = it }
                        }
                    }
                    reply = if (loopResult.success) {
                        if (canReadPrivateContext) appendHistory(prompt, loopResult.replyText)
                        RoseResponseComposer.composeUserReply(loopResult.replyText)
                    } else {
                        if (canReadPrivateContext) {
                            selfImprovement.recordFailure(
                                prompt,
                                loopResult.lastAudit.findings.firstOrNull() ?: "Loop failed",
                                "Open Studio → AI Brain, paste a free cloud API key, and tap Smart Connect."
                            )
                        }
                        RoseResponseComposer.composeUserReply(loopResult.replyText)
                    }
                }
            } else if (enableAgenticLoop && decision.handler == CoreAgentId.JARVIS) {
                val loop = AgenticToolLoop(
                    aiRouter = aiRouter,
                    toolExecutor = toolExecutor,
                    registry = registry,
                    ultronVerifier = ultronVerifier,
                    maxRounds = 4,
                    toolGuard = { toolName ->
                        val cap = permissionPolicy.capabilityForTool(toolName)
                        when {
                            !permissionPolicy.isAllowed(speaker, cap) ->
                                "Access restricted: ${speaker.displayName} (${speaker.role.label}) lacks permission for ${cap.label} ($toolName)."
                            permissionPolicy.requiresStrongAuth(cap) && !strongAuthConfirmed ->
                                "Strong owner authentication required before running $toolName (${cap.label}). Run it directly via a confirmed command."
                            else -> null
                        }
                    },
                    modelRegistry = modelRegistry,
                    taskId = taskId,
                    specialistAgentId = "planner"
                )
                val loopResult = loop.run(
                    userPrompt = prompt,
                    core = decision.handler,
                    department = decision.department,
                    systemPrompt = sysPrompt,
                    history = if (canReadPrivateContext) snapshotHistory(8) else emptyList(),
                    drainSteering = drainSteering,
                    onProgress = onProgress
                )
                usedProvider = loopResult.usedProvider
                usedModelLabelRef[0] = loopResult.usedModel ?: loopResult.usedProvider
                tokensUsedRef[0] = loopResult.totalTokens
                if (!loopResult.usedModel.isNullOrBlank()) agentModelMap["planner"] = loopResult.usedModel
                planSteps.addAll(loopResult.planSteps)
                audit = loopResult.lastAudit
                finalOutcome = loopResult.toolOutcomes.lastOrNull()
                if (!loopResult.success) {
                    errorClass = ProcessRewardVerifier.classifyError(finalOutcome?.error, loopResult.lastAudit.summary)
                }

                // Collect files written explicitly via tool calls
                loopResult.toolOutcomes.forEach { out ->
                    if (out.toolName == "file_write" && out.claimedSuccess) {
                        out.evidence.firstOrNull { it.kind == "file_path" }?.detail?.let { path ->
                            savedFiles.add(path)
                            if (path.endsWith(".html", true) || path.endsWith(".htm", true)) previewPath = path
                        }
                    }
                    if (out.toolName == "preview_html" && out.claimedSuccess) {
                        out.evidence.firstOrNull { it.kind == "preview_path" }?.detail?.let { previewPath = it }
                    }
                }

                reply = if (loopResult.success) {
                    if (canReadPrivateContext) appendHistory(prompt, loopResult.replyText)
                    RoseResponseComposer.composeUserReply(loopResult.replyText)
                } else {
                    if (canReadPrivateContext) {
                        selfImprovement.recordFailure(
                            prompt,
                            loopResult.lastAudit.findings.firstOrNull() ?: "Loop failed",
                            "Open Studio → AI Brain, paste a free cloud API key, and tap Smart Connect."
                        )
                    }
                    RoseResponseComposer.composeUserReply(loopResult.replyText)
                }
            } else {
                val messages = ((if (canReadPrivateContext) snapshotHistory(8) else emptyList()) + ChatMessage("user", prompt))
                val specialistId = when {
                    decision.department.id == "engineering" -> "coder"
                    decision.department.id == "research" -> "researcher"
                    decision.department.id == "finance_legal" -> "security"
                    decision.department.id == "memory_admin" -> "memory_docs"
                    decision.handler == CoreAgentId.ULTRON -> "verifier"
                    else -> "automation"
                }
                onProgress(
                    TaskRunStep(
                        id = "llm-reply",
                        label = "ROSE thinking...",
                        status = TaskStepStatus.RUNNING,
                        detail = decision.department.shortName
                    )
                )
                val aiResult = if (modelRegistry != null &&
                    modelRegistry.resolveCandidates(specialistId, defaultModelByAccount = defaultModelsProvider()).isNotEmpty()
                ) {
                    modelRegistry.completeForAgent(
                        agentId = specialistId,
                        messages = messages,
                        systemPrompt = sysPrompt,
                        taskId = taskId,
                        defaultModelByAccount = defaultModelsProvider()
                    )
                } else {
                    aiRouter.complete(messages, systemPrompt = sysPrompt)
                }
                usedProvider = aiResult.providerId
                val modelLabel = aiResult.actualModel?.takeIf { it.isNotBlank() }
                    ?: aiResult.model?.let { "${aiResult.providerId ?: "cloud"}:$it" }
                    ?: aiResult.providerId
                usedModelLabelRef[0] = modelLabel
                if (!modelLabel.isNullOrBlank()) agentModelMap[specialistId] = modelLabel
                tokensUsedRef[0] = aiResult.totalTokens
                fallbackUsedRef[0] = aiResult.fallbackUsed
                reply = if (aiResult.success) {
                    if (canReadPrivateContext) appendHistory(prompt, aiResult.text)
                    planSteps.add("AI reasoning complete via ${aiResult.providerId}${if (aiResult.fallbackUsed) " (fallback)" else ""}")
                    onProgress(
                        TaskRunStep(
                            id = "llm-reply",
                            label = "Reply ready (${aiResult.latencyMs}ms)",
                            status = TaskStepStatus.DONE,
                            detail = aiResult.actualModel ?: aiResult.model ?: aiResult.providerId.orEmpty()
                        )
                    )
                    RoseResponseComposer.composeUserReply(aiResult.text)
                } else {
                    errorClass = ProcessRewardVerifier.classifyError(aiResult.error, aiResult.text)
                    planSteps.add("AI provider unavailable: ${aiResult.error}")
                    onProgress(
                        TaskRunStep(
                            id = "llm-reply",
                            label = "AI provider unavailable",
                            status = TaskStepStatus.FAILED,
                            detail = aiResult.error.orEmpty()
                        )
                    )
                    if (canReadPrivateContext) {
                        selfImprovement.recordFailure(
                            prompt,
                            aiResult.error ?: "AI unavailable",
                            "Open Studio → AI Brain, paste a free OpenRouter/Gemini/Groq/NVIDIA key, and tap Smart Connect."
                        )
                    }
                    aiResult.text
                }
            }

            // Safety net: if the LLM wrote HTML/CSS/JS markdown blocks instead of calling file_write,
            // automatically extract and save them when speaker is authorized for SYSTEM_FILES.
            if (canReadPrivateContext) {
                val extracted = WorkspaceFileExtractor.extractFromMarkdown(reply, prompt)
                if (extracted.isNotEmpty()) {
                    val bundledHtml = extracted.firstOrNull { it.relativePath.endsWith(".html", true) }?.let { htmlFile ->
                        WorkspaceFileExtractor.buildPreviewHtml(htmlFile.content, extracted)
                    }
                    extracted.forEach { f ->
                        val contentToWrite = if (bundledHtml != null && f.relativePath.endsWith(".html", true)) {
                            bundledHtml
                        } else f.content
                        val writeOut = toolExecutor.execute(
                            "file_write",
                            mapOf("path" to f.relativePath, "content" to contentToWrite)
                        )
                        if (writeOut.claimedSuccess) {
                            val savedPath = writeOut.evidence.firstOrNull { it.kind == "file_path" }?.detail ?: f.relativePath
                            if (savedPath !in savedFiles) savedFiles.add(savedPath)
                            if (savedPath.endsWith(".html", true) || savedPath.endsWith(".htm", true)) {
                                previewPath = savedPath
                            }
                            planSteps.add("Auto-saved file: $savedPath")
                            onProgress(
                                TaskRunStep(
                                    id = "autosave-$savedPath",
                                    label = "Saved $savedPath",
                                    status = TaskStepStatus.DONE,
                                    detail = "${contentToWrite.length} chars ready for live preview"
                                )
                            )
                        }
                    }
                }
            }

            registry.updateAgentState(
                CoreAgentId.ULTRON.nodeId,
                if (audit.approved) AgentRuntimeState.DONE else AgentRuntimeState.WAITING,
                if (audit.approved) "Response reviewed" else "Provider setup needed",
                1f,
                fromNodeId = decision.handler.nodeId
            )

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

            val effectiveRouteMode = if (executedPlan != null) RouteMode.SYS2_DAG else cogRoute.routeMode
            recordEpisodeSafe(
                taskId = taskId,
                goal = prompt,
                taskClass = cogRoute.taskClass,
                routeMode = effectiveRouteMode,
                skillId = null,
                promptVariantId = activeVariantId,
                agentModelMap = agentModelMap,
                outcomeStatus = if (audit.approved) "VERIFIED" else "FAILED",
                errorClass = if (audit.approved) ErrorClass.NONE else errorClass,
                errorDetail = if (audit.approved) "" else audit.findings.joinToString("; "),
                repairedFromSys1 = repairedFromSys1,
                predictedConf = cogRoute.predictedConf,
                verifiedScore = if (audit.approved) 1f else 0f,
                tokensEst = tokensUsedRef[0],
                latencyMs = System.currentTimeMillis() - startedAtMs,
                isGuest = isGuestSession
            )

            return OrchestrationResult(
                routedTo = decision.handler,
                department = decision.department,
                activeSubAgents = assignedAgents.map { it.name },
                replyText = reply,
                planSteps = planSteps,
                executionOutcome = finalOutcome,
                ultronAudit = audit,
                usedProvider = usedProvider,
                savedFiles = savedFiles.distinct(),
                previewHtmlPath = previewPath,
                traceMessages = messageBus?.recentMessages(limit = 40, taskId = taskId).orEmpty(),
                taskPlan = executedPlan,
                usedModelLabel = usedModelLabelRef[0],
                fallbackUsed = fallbackUsedRef[0],
                tokensUsed = tokensUsedRef[0],
                routeMode = effectiveRouteMode,
                taskClass = cogRoute.taskClass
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

        val toolErrClass = if (audit.approved) ErrorClass.NONE else ProcessRewardVerifier.classifyError(finalOutcome?.error, finalOutcome?.outputSummary.orEmpty())
        recordEpisodeSafe(
            taskId = "tool-${startedAtMs}",
            goal = prompt,
            taskClass = TaskClass.FAST_TOOL,
            routeMode = RouteMode.SYS1_TOOL,
            skillId = null,
            promptVariantId = null,
            agentModelMap = emptyMap(),
            outcomeStatus = if (audit.approved) "VERIFIED" else "FAILED",
            errorClass = toolErrClass,
            errorDetail = if (audit.approved) "" else audit.findings.joinToString("; "),
            repairedFromSys1 = repairedFromSys1,
            predictedConf = cogRoute.predictedConf,
            verifiedScore = if (audit.approved) 1f else 0f,
            tokensEst = 0,
            latencyMs = System.currentTimeMillis() - startedAtMs,
            isGuest = isGuestSession
        )

        return OrchestrationResult(
            routedTo = decision.handler,
            department = decision.department,
            activeSubAgents = assignedAgents.map { it.name },
            replyText = reply,
            planSteps = planSteps,
            executionOutcome = finalOutcome,
            ultronAudit = audit,
            usedProvider = usedProvider,
            savedFiles = savedFiles.distinct(),
            previewHtmlPath = previewPath,
            tokensUsed = 0,
            routeMode = RouteMode.SYS1_TOOL,
            taskClass = TaskClass.FAST_TOOL
        )
    }

    private fun recordEpisodeSafe(
        taskId: String,
        goal: String,
        taskClass: TaskClass,
        routeMode: RouteMode,
        skillId: String?,
        promptVariantId: String?,
        agentModelMap: Map<String, String>,
        outcomeStatus: String,
        errorClass: ErrorClass,
        errorDetail: String,
        repairedFromSys1: Boolean,
        predictedConf: Float,
        verifiedScore: Float,
        tokensEst: Int,
        latencyMs: Long,
        isGuest: Boolean
    ) {
        val repo = episodeRepo ?: return
        runCatching {
            val mapJson = JSONObject().apply {
                agentModelMap.forEach { (k, v) -> put(k, v) }
            }.toString()
            repo.recordEpisode(
                EpisodeRecord(
                    episodeId = "ep_${taskId}_${System.nanoTime().toString().takeLast(6)}",
                    taskId = taskId,
                    goalText = goal,
                    taskClass = taskClass,
                    routeMode = routeMode,
                    skillId = skillId,
                    promptVariantId = promptVariantId,
                    agentModelMapJson = mapJson,
                    outcomeStatus = outcomeStatus,
                    errorClass = errorClass,
                    errorDetail = errorDetail,
                    repairedFromSys1 = repairedFromSys1,
                    predictedConf = predictedConf,
                    verifiedScore = verifiedScore,
                    tokensEst = tokensEst,
                    latencyMs = latencyMs,
                    isGuest = isGuest
                )
            )
            // Update bandit/calibration stats strictly on Owner episodes (never Guest!)
            if (!isGuest) {
                val ok = verifiedScore >= 0.8f
                repo.updateReliability("route:${taskClass.id}", ok, latencyMs, tokensEst)
                agentModelMap.values.distinct().forEach { modelKey ->
                    repo.updateReliability("model:${modelKey}:${taskClass.id}", ok, latencyMs, tokensEst)
                }
            }
        }
    }

    private fun extractToolArgs(tool: String, prompt: String): Map<String, String> = when (tool) {
        "open_app" -> {
            val cleaned = prompt
                .replace(Regex("(?i)^.*?(open|launch)\\s+"), "")
                .replace(Regex("(?i)\\s+(right now|now|please|app)$"), "")
                .trim()
            mapOf("app_query" to cleaned)
        }
        "tap_element" -> {
            val cleaned = prompt.replace(Regex("(?i)^(tap|click|press)\\s+"), "").trim()
            mapOf("target" to cleaned)
        }
        "type_text" -> {
            val cleaned = prompt.replace(Regex("(?i)^(type|write into)\\s+"), "").trim()
            mapOf("text" to cleaned)
        }
        "remember_fact" -> {
            val cleaned = prompt.replace(Regex("(?i)^(remember(\\s+that)?|save note|note:)\\s*"), "").trim()
            mapOf("fact" to cleaned)
        }
        "clipboard_write" -> {
            val cleaned = prompt.replace(Regex("(?i)^copy(\\s+to\\s+clipboard)?\\s*"), "").trim()
            mapOf("text" to cleaned)
        }
        "github_search" -> {
            val cleaned = prompt.replace(Regex("(?i)^(find|search)\\s+github(\\s+for)?\\s*"), "").trim()
            mapOf("query" to cleaned.ifBlank { "android ai agent" })
        }
        "preview_html" -> {
            val match = Regex("([a-zA-Z0-9_/-]+\\.html?)", RegexOption.IGNORE_CASE).find(prompt)?.groupValues?.getOrNull(1)
            mapOf("path" to match.orEmpty())
        }
        "media_control" -> {
            val lower = prompt.lowercase()
            val act = when {
                lower.contains("pause") -> "pause"
                lower.contains("skip") || lower.contains("next") -> "next"
                lower.contains("prev") -> "previous"
                lower.contains("stop") -> "stop"
                lower.contains("play") || lower.contains("resume") -> "play"
                else -> "toggle"
            }
            mapOf("action" to act)
        }
        "volume_set" -> {
            val lower = prompt.lowercase()
            val stream = when {
                lower.contains("ring") -> "ring"
                lower.contains("alarm") -> "alarm"
                lower.contains("notif") -> "notification"
                else -> "media"
            }
            val pct = Regex("\\b(\\d{1,3})\\b").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 50
            mapOf("stream" to stream, "level" to pct.toString())
        }
        "brightness_set" -> {
            val lower = prompt.lowercase()
            val explicit = Regex("\\b(\\d{1,3})\\b").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val pct = when {
                explicit != null -> explicit.coerceIn(5, 100)
                lower.contains("max") || lower.contains("high") -> 90
                lower.contains("low") || lower.contains("down") -> 25
                lower.contains("up") -> 75
                else -> 50
            }
            mapOf("level" to pct.toString())
        }
        "downloads_search" -> {
            val cleaned = prompt
                .replace(Regex("(?i)^.*?(downloads?\\s*(folder)?\\s*(for)?)\\s*"), "")
                .replace(Regex("(?i)\\b(find|search|list|show|my|in|the|file|files|document|from)\\b"), "")
                .trim()
            mapOf("query" to cleaned)
        }
        "swipe_screen" -> {
            val dir = Regex("(?i)\\b(up|down|left|right)\\b").find(prompt)?.groupValues?.getOrNull(1)?.lowercase() ?: "up"
            mapOf("direction" to dir)
        }
        "screen_screenshot" -> mapOf("prompt" to prompt)
        "calculate" -> mapOf("expression" to prompt)
        "termux_run" -> mapOf("command" to prompt.substringAfter(":").trim())
        else -> mapOf("query" to prompt)
    }
}

