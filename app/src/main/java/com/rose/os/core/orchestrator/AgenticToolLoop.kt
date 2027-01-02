package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelRegistry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

enum class TaskStepStatus {
    RUNNING,
    DONE,
    FAILED,
    STEER
}

data class TaskRunStep(
    val id: String,
    val label: String,
    val status: TaskStepStatus,
    val detail: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class TaskRunState(
    val runId: String,
    val prompt: String,
    val activeCore: CoreAgentId,
    val departmentName: String,
    val phase: String,
    val steps: List<TaskRunStep>,
    val startedAtMs: Long = System.currentTimeMillis(),
    val steeringCount: Int = 0
)

data class AgenticLoopResult(
    val success: Boolean,
    val replyText: String,
    val toolOutcomes: List<ExecutionOutcome>,
    val planSteps: List<String>,
    val lastAudit: UltronAuditResult,
    val usedProvider: String? = null,
    val roundsExecuted: Int = 0,
    val totalTokens: Int = 0,
    val usedModel: String? = null
)

private sealed interface ParsedLoopAction {
    data class ToolCall(val tool: String, val args: Map<String, String>, val thought: String) : ParsedLoopAction
    data class FinalReply(val reply: String) : ParsedLoopAction
    data class PlainFallback(val text: String) : ParsedLoopAction
}

class AgenticToolLoop(
    private val aiRouter: AiRouter,
    private val toolExecutor: ToolExecutor,
    private val registry: RoseEcosystemRegistry,
    private val ultronVerifier: UltronVerifier = UltronVerifier(),
    private val maxRounds: Int = 4,
    private val toolGuard: (String) -> String? = { null },
    private val modelRegistry: ModelRegistry? = null,
    private val taskId: String? = null,
    private val specialistAgentId: String = "planner"
) {
    suspend fun run(
        userPrompt: String,
        core: CoreAgentId,
        department: DepartmentSpec,
        systemPrompt: String,
        history: List<ChatMessage> = emptyList(),
        drainSteering: () -> List<String> = { emptyList() },
        onProgress: (TaskRunStep) -> Unit = {}
    ): AgenticLoopResult {
        val transcript = history.takeLast(6).toMutableList()
        transcript.add(ChatMessage("user", userPrompt))

        val planSteps = mutableListOf<String>()
        val toolOutcomes = mutableListOf<ExecutionOutcome>()
        var lastAudit = UltronAuditResult(
            approved = true,
            confidence = 0.85f,
            findings = emptyList(),
            summary = "ULTRON Verified: reasoning completed."
        )
        var usedProvider: String? = null
        var totalTokensUsed = 0
        var lastUsedModel: String? = null

        val protocolPrompt = buildString {
            append(systemPrompt)
            append("\n\n")
            append(
                """
                TOOL LOOP PROTOCOL (optional when a real action helps):
                You can either call ONE tool at a time OR finish with your final answer.
                Available tools:
                - file_write {path, content} — save real code/HTML/CSS/JS/text files into ROSE workspace
                - file_read {path} — read a file from ROSE workspace
                - file_list {} — list files in ROSE workspace
                - preview_html {path} — open an HTML file in ROSE's live in-app preview
                - open_app {app_query} — launch an installed Android app
                - read_screen {} — inspect visible screen elements
                - tap_element {target} — tap visible UI button/text
                - scroll_screen {} / scroll_back {} — scroll screen forward or backward
                - type_text {text} — type into focused field
                - press_back {} / press_home {} — perform Android global navigation
                - device_status {} — read battery, storage, AI status
                - time_date {} / calculate {expression} — local clock & safe arithmetic
                - notifications_read {} — read recent notifications
                - clipboard_read {} / clipboard_write {text}
                - remember_fact {fact} / recall_memory {} / learned_apps {}
                - github_search {query} — discover live open-source GitHub repositories
                - create_skill {name, description, body} — create a reusable SKILL.md skill
                - audit_integrations {} — audit all marketplace extensions
                - proactive_brief {} — summarize device health & next suggestions

                To run a tool, reply with ONLY valid JSON:
                {"action":"tool","tool":"<name>","args":{"key":"value"},"thought":"short reason"}

                When finished (or for normal chat), reply with ONLY valid JSON:
                {"action":"final","reply":"your helpful response"}
                (If you include HTML/CSS/JS files, prefer calling file_write first so the real files exist, then reply with action=final.)
                """.trimIndent()
            )
        }

        val deptAgents = registry.subAgentsForDepartment(department.id).take(3)
        var roundsDone = 0

        for (round in 1..maxRounds) {
            currentCoroutineContext().ensureActive()
            roundsDone = round

            // Apply any live mid-task steering sent by the user while previous step ran
            val steeringNotes = drainSteering()
            if (steeringNotes.isNotEmpty()) {
                val combined = steeringNotes.joinToString("\n- ", prefix = "- ")
                transcript.add(
                    ChatMessage(
                        "user",
                        "[LIVE USER UPDATE MID-TASK — prioritize immediately]:\n$combined"
                    )
                )
                steeringNotes.forEachIndexed { idx, note ->
                    val stepText = "Steered mid-task: ${note.take(80)}"
                    planSteps.add(stepText)
                    onProgress(
                        TaskRunStep(
                            id = "steer-$round-$idx",
                            label = "User steering applied",
                            status = TaskStepStatus.STEER,
                            detail = note.take(120)
                        )
                    )
                }
            }

            val stepId = "think-$round"
            onProgress(
                TaskRunStep(
                    id = stepId,
                    label = "${core.name} planning (step $round/$maxRounds)",
                    status = TaskStepStatus.RUNNING,
                    detail = department.shortName
                )
            )
            registry.updateAgentState(
                core.nodeId,
                AgentRuntimeState.THINKING,
                "Step $round/$maxRounds (${department.shortName})",
                progress = (round.toFloat() / (maxRounds + 1)).coerceIn(0.15f, 0.85f),
                fromNodeId = CoreAgentId.ROSE.nodeId
            )

            val aiRes = if (modelRegistry != null) {
                modelRegistry.completeForAgent(
                    agentId = specialistAgentId,
                    messages = transcript,
                    systemPrompt = protocolPrompt,
                    taskId = taskId
                )
            } else {
                aiRouter.complete(transcript, systemPrompt = protocolPrompt)
            }
            usedProvider = aiRes.providerId
            totalTokensUsed += aiRes.totalTokens
            lastUsedModel = aiRes.actualModel ?: aiRes.model
            if (!aiRes.success) {
                onProgress(
                    TaskRunStep(
                        id = stepId,
                        label = "AI provider unavailable",
                        status = TaskStepStatus.FAILED,
                        detail = aiRes.error ?: aiRes.text.take(100)
                    )
                )
                return AgenticLoopResult(
                    success = false,
                    replyText = aiRes.text,
                    toolOutcomes = toolOutcomes,
                    planSteps = planSteps,
                    lastAudit = UltronAuditResult(false, 0.2f, listOf(aiRes.error ?: "AI failed"), "AI unavailable"),
                    usedProvider = usedProvider,
                    roundsExecuted = roundsDone,
                    totalTokens = totalTokensUsed,
                    usedModel = lastUsedModel
                )
            }

            onProgress(
                TaskRunStep(
                    id = stepId,
                    label = "${core.name} step $round ready",
                    status = TaskStepStatus.DONE,
                    detail = "${aiRes.model ?: aiRes.providerId ?: "AI"} (${aiRes.latencyMs}ms)"
                )
            )

            when (val parsed = parseAction(aiRes.text)) {
                is ParsedLoopAction.FinalReply -> {
                    planSteps.add("${core.name} completed in $round step(s)")
                    return AgenticLoopResult(
                        success = true,
                        replyText = parsed.reply,
                        toolOutcomes = toolOutcomes,
                        planSteps = planSteps,
                        lastAudit = lastAudit,
                        usedProvider = usedProvider,
                        roundsExecuted = roundsDone,
                        totalTokens = totalTokensUsed,
                        usedModel = lastUsedModel
                    )
                }

                is ParsedLoopAction.PlainFallback -> {
                    planSteps.add("${core.name} replied directly")
                    return AgenticLoopResult(
                        success = true,
                        replyText = parsed.text,
                        toolOutcomes = toolOutcomes,
                        planSteps = planSteps,
                        lastAudit = lastAudit,
                        usedProvider = usedProvider,
                        roundsExecuted = roundsDone,
                        totalTokens = totalTokensUsed,
                        usedModel = lastUsedModel
                    )
                }

                is ParsedLoopAction.ToolCall -> {
                    currentCoroutineContext().ensureActive()
                    val toolStepId = "tool-$round-${parsed.tool}"
                    val thought = parsed.thought.ifBlank { "Executing ${parsed.tool}" }
                    planSteps.add("Tool ${parsed.tool}: $thought")
                    onProgress(
                        TaskRunStep(
                            id = toolStepId,
                            label = "Running ${parsed.tool}",
                            status = TaskStepStatus.RUNNING,
                            detail = thought
                        )
                    )
                    deptAgents.forEach { agent ->
                        registry.updateAgentState(
                            agent.id,
                            AgentRuntimeState.EXECUTING,
                            "${parsed.tool}: ${thought.take(36)}",
                            progress = 0.6f,
                            fromNodeId = core.nodeId
                        )
                    }

                    val denial = toolGuard(parsed.tool)
                    if (denial != null) {
                        val deniedOutcome = ExecutionOutcome(
                            toolName = parsed.tool,
                            claimedSuccess = false,
                            evidence = emptyList(),
                            outputSummary = denial,
                            error = "PERMISSION_DENIED"
                        )
                        toolOutcomes.add(deniedOutcome)
                        val deniedAudit = UltronAuditResult(
                            approved = false,
                            confidence = 1f,
                            findings = listOf(denial),
                            summary = "ULTRON Denied: insufficient access level."
                        )
                        lastAudit = deniedAudit
                        registry.updateAgentState(
                            CoreAgentId.ULTRON.nodeId,
                            AgentRuntimeState.ERROR,
                            "Blocked ${parsed.tool}",
                            progress = 0.85f,
                            fromNodeId = core.nodeId
                        )
                        onProgress(
                            TaskRunStep(
                                id = toolStepId,
                                label = "⚠ ${parsed.tool} blocked",
                                status = TaskStepStatus.FAILED,
                                detail = denial.take(110)
                            )
                        )
                        transcript.add(ChatMessage("assistant", aiRes.text))
                        transcript.add(
                            ChatMessage(
                                "user",
                                "TOOL_RESULT (${parsed.tool}): success=false; output=$denial; error=PERMISSION_DENIED\nExplain clearly to the user without retrying restricted tools."
                            )
                        )
                        continue
                    }

                    val outcome = toolExecutor.execute(parsed.tool, parsed.args)
                    toolOutcomes.add(outcome)

                    registry.updateAgentState(
                        CoreAgentId.ULTRON.nodeId,
                        AgentRuntimeState.THINKING,
                        "Verifying ${parsed.tool}",
                        progress = 0.85f,
                        fromNodeId = core.nodeId
                    )
                    val audit = ultronVerifier.verify(outcome)
                    lastAudit = audit

                    onProgress(
                        TaskRunStep(
                            id = toolStepId,
                            label = if (audit.approved) "✓ ${parsed.tool} verified" else "⚠ ${parsed.tool} check",
                            status = if (audit.approved) TaskStepStatus.DONE else TaskStepStatus.FAILED,
                            detail = outcome.outputSummary.take(110)
                        )
                    )

                    transcript.add(ChatMessage("assistant", aiRes.text))
                    transcript.add(
                        ChatMessage(
                            "user",
                            "TOOL_RESULT (${parsed.tool}): success=${audit.approved}; output=${outcome.outputSummary.take(1200)}; error=${outcome.error ?: "none"}\nContinue with next tool call JSON or return {\"action\":\"final\",\"reply\":\"...\"}."
                        )
                    )
                }
            }
        }

        val lastSummary = toolOutcomes.lastOrNull()?.outputSummary.orEmpty()
        val finalNote = if (lastSummary.isNotBlank()) {
            "Reached the $maxRounds-step safety step limit after executing ${toolOutcomes.size} tool(s). Latest result:\n$lastSummary"
        } else {
            "Reached the $maxRounds-step safety step limit before finishing."
        }
        return AgenticLoopResult(
            success = toolOutcomes.isNotEmpty() && lastAudit.approved,
            replyText = finalNote,
            toolOutcomes = toolOutcomes,
            planSteps = planSteps,
            lastAudit = lastAudit,
            usedProvider = usedProvider,
            roundsExecuted = roundsDone
        )
    }

    private fun parseAction(raw: String): ParsedLoopAction {
        val trimmed = raw.trim()
        val candidate = extractJsonObject(trimmed) ?: return ParsedLoopAction.PlainFallback(trimmed)
        return try {
            val obj = JSONObject(candidate)
            when (obj.optString("action").lowercase()) {
                "tool" -> {
                    val tool = obj.optString("tool").trim()
                    if (tool.isBlank()) return ParsedLoopAction.PlainFallback(trimmed)
                    val argsObj = obj.optJSONObject("args")
                    val args = buildMap {
                        if (argsObj != null) {
                            val keys = argsObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                put(k, argsObj.opt(k)?.toString().orEmpty())
                            }
                        }
                    }
                    ParsedLoopAction.ToolCall(tool, args, obj.optString("thought"))
                }
                "final" -> {
                    val reply = obj.optString("reply").ifBlank { obj.optString("message") }.trim()
                    if (reply.isBlank()) ParsedLoopAction.PlainFallback(trimmed)
                    else ParsedLoopAction.FinalReply(reply)
                }
                else -> ParsedLoopAction.PlainFallback(trimmed)
            }
        } catch (_: Exception) {
            ParsedLoopAction.PlainFallback(trimmed)
        }
    }

    internal fun extractJsonObject(text: String): String? {
        val fenceRegex = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```", RegexOption.IGNORE_CASE)
        fenceRegex.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        if (text.startsWith("{") && text.endsWith("}")) return text
        val actionMatch = Regex("\\{\\s*\"action\"\\s*:").find(text) ?: return null
        val start = actionMatch.range.first
        var depth = 0
        var inString = false
        var escape = false
        for (i in start until text.length) {
            val ch = text[i]
            if (escape) {
                escape = false
                continue
            }
            if (inString) {
                if (ch == '\\') escape = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }
}
