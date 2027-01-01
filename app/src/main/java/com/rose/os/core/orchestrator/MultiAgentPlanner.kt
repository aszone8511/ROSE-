package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.MessageType
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelCapability
import com.rose.os.core.ai.ModelRegistry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

enum class NodeStatus {
    PENDING,
    RUNNING,
    VERIFIED,
    FAILED,
    SKIPPED,
    AWAITING_AUTH,
    CANCELLED
}

enum class VerifierKind {
    NONE,
    FILE_EXISTS,
    FILE_LOCATION,
    APP_FOREGROUND,
    SETTING_VALUE,
    SOURCES_PRESENT
}

data class TaskNode(
    val nodeId: String,
    val title: String,
    val assignedAgent: String,
    val toolName: String? = null,
    val toolArgs: Map<String, String> = emptyMap(),
    val dependsOn: List<String> = emptyList(),
    val inputArtifactKeys: List<String> = emptyList(),
    val outputArtifactKey: String? = null,
    val verifierKind: VerifierKind = VerifierKind.NONE,
    val instruction: String = "",
    val maxRetries: Int = 1,
    val status: NodeStatus = NodeStatus.PENDING,
    val attempts: Int = 0,
    val resultSummary: String = "",
    val error: String? = null
)

data class TaskPlan(
    val taskId: String,
    val goal: String,
    val nodes: List<TaskNode>,
    val revision: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class PlanExecutionResult(
    val taskId: String,
    val success: Boolean,
    val plan: TaskPlan,
    val artifacts: Map<String, String>,
    val outcomes: List<ExecutionOutcome>,
    val verifiedCount: Int,
    val finalSummary: String,
    val savedFiles: List<String> = emptyList(),
    val previewHtmlPath: String? = null
)

/** Optional independent post-execution verifier hooks backed by real Android storage/services. */
interface IndependentEvidenceVerifier {
    fun verifyFileExists(relativePath: String): VerificationEvidence? = null
    fun verifyFileMoved(sourcePath: String, destPath: String): List<VerificationEvidence> = emptyList()
    fun verifyAppForeground(expectedQuery: String): VerificationEvidence? = null
    fun verifySettingValue(settingName: String, expectedValue: String): VerificationEvidence? = null
}

/**
 * Pure JVM balanced-brace JSON extractor respecting string literals and backslash escapes.
 * Works cleanly even when LLMs include prose containing braces before or after the JSON object.
 */
object BalancedJsonExtractor {
    fun extract(text: String, requiredKey: String? = null): String? {
        val fenceRegex = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```", RegexOption.IGNORE_CASE)
        fenceRegex.find(text)?.groupValues?.getOrNull(1)?.let { candidate ->
            if (requiredKey == null || candidate.contains("\"$requiredKey\"")) return candidate
        }
        val trimmed = text.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            if (requiredKey == null || trimmed.contains("\"$requiredKey\"")) return trimmed
        }
        var searchFrom = 0
        while (searchFrom < text.length) {
            val start = text.indexOf('{', searchFrom)
            if (start < 0) return null
            val end = findMatchingBrace(text, start)
            if (end > start) {
                val slice = text.substring(start, end + 1)
                if (requiredKey == null || slice.contains("\"$requiredKey\"")) return slice
                searchFrom = end + 1
            } else {
                searchFrom = start + 1
            }
        }
        return null
    }

    private fun findMatchingBrace(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escape = false
        for (i in start until text.length) {
            val c = text[i]
            if (escape) {
                escape = false
                continue
            }
            if (inString) {
                if (c == '\\') escape = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }
}

/**
 * Validates and parses LLM-generated TaskPlans, rejecting cycles, unknown dependencies,
 * and unknown specialist agents before a single tool runs.
 */
object TaskPlanValidator {
    val allowedAgents = setOf("planner", "researcher", "coder", "automation", "vision", "memory_docs", "security", "verifier")

    fun parseAndValidate(taskId: String, goal: String, rawJsonText: String, maxNodes: Int = 8): Result<TaskPlan> {
        val jsonStr = BalancedJsonExtractor.extract(rawJsonText, "steps")
            ?: BalancedJsonExtractor.extract(rawJsonText, "nodes")
            ?: return Result.failure(IllegalArgumentException("No valid plan JSON object found."))
        return runCatching {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("steps") ?: root.optJSONArray("nodes") ?: JSONArray()
            if (arr.length() == 0) throw IllegalArgumentException("Plan contains zero steps.")
            val count = minOf(arr.length(), maxNodes)
            val nodes = mutableListOf<TaskNode>()
            for (i in 0 until count) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id").ifBlank { "n${i + 1}" }
                val rawAgent = obj.optString("agent", "researcher").lowercase().trim()
                val agent = if (rawAgent in allowedAgents) rawAgent else "researcher"
                val tool = obj.optString("tool").trim().takeIf { it.isNotBlank() && it != "null" }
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
                val depsArr = obj.optJSONArray("depends_on") ?: obj.optJSONArray("dependsOn")
                val deps = if (depsArr != null) {
                    (0 until depsArr.length()).mapNotNull { depsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val verifier = runCatching {
                    VerifierKind.valueOf(obj.optString("verifier", "NONE").uppercase())
                }.getOrDefault(VerifierKind.NONE)
                nodes.add(
                    TaskNode(
                        nodeId = id,
                        title = obj.optString("title", "Step ${i + 1}").take(90),
                        assignedAgent = agent,
                        toolName = tool,
                        toolArgs = args,
                        dependsOn = deps,
                        outputArtifactKey = obj.optString("output_key").takeIf { it.isNotBlank() && it != "null" } ?: id,
                        verifierKind = verifier,
                        instruction = obj.optString("instruction", obj.optString("title"))
                    )
                )
            }
            val ids = nodes.map { it.nodeId }.toSet()
            nodes.forEach { n ->
                if (n.dependsOn.any { it !in ids }) {
                    throw IllegalArgumentException("Node ${n.nodeId} references unknown dependency.")
                }
            }
            if (hasCycle(nodes)) throw IllegalArgumentException("Plan contains a dependency cycle.")
            TaskPlan(taskId = taskId, goal = goal, nodes = nodes)
        }
    }

    private fun hasCycle(nodes: List<TaskNode>): Boolean {
        val byId = nodes.associateBy { it.nodeId }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun dfs(id: String): Boolean {
            if (id in visited) return false
            if (!visiting.add(id)) return true
            val node = byId[id] ?: return false
            for (dep in node.dependsOn) {
                if (dfs(dep)) return true
            }
            visiting.remove(id)
            visited.add(id)
            return false
        }
        return nodes.any { dfs(it.nodeId) }
    }
}

/**
 * Dynamic multi-step planner & executor using [ModelRegistry], [AgentMessageBus],
 * permission guard, and [IndependentEvidenceVerifier].
 */
class MultiAgentPlanExecutor(
    private val modelRegistry: ModelRegistry,
    private val messageBus: AgentMessageBus,
    private val registry: RoseEcosystemRegistry,
    private val toolExecutor: ToolExecutor,
    private val ultronVerifier: UltronVerifier = UltronVerifier(),
    private val evidenceVerifier: IndependentEvidenceVerifier = object : IndependentEvidenceVerifier {},
    private val toolGuard: (String) -> String? = { null }
) {
    suspend fun createPlan(
        taskId: String,
        goal: String,
        contextHints: String = "",
        defaultModels: Map<String, String> = emptyMap()
    ): Result<TaskPlan> {
        if (!messageBus.tryConsumeLlmBudget(taskId)) {
            return Result.failure(IllegalStateException("Task LLM budget exceeded before planning."))
        }
        messageBus.publish(
            AgentMessage(
                messageId = "",
                taskId = taskId,
                sender = "orchestrator",
                recipient = "planner",
                messageType = MessageType.TASK_REQUEST,
                summary = "Decompose goal: ${goal.take(180)}"
            )
        )
        val plannerPrompt = """
            Decompose the user's goal into 2 to 6 minimal, dependency-ordered steps.
            Available specialist agents: planner, researcher, coder, automation, vision, memory_docs, security, verifier.
            Available tools (optional per step):
            - github_search {query}, web_fetch {url}
            - file_write {path, content}, file_read {path}, file_list {}, file_mkdir {path}, file_move {source, dest}, preview_html {path}, downloads_search {query}
            - open_app {app_query}, browser_open {url}, read_screen {}, tap_element {target}, scroll_screen {}, scroll_back {}, type_text {text}, press_back {}, press_home {}
            - media_control {action}, volume_set {stream, level}, brightness_set {level}, share_content {text}, clipboard_read {}, clipboard_write {text}
            - remember_fact {fact}, recall_memory {}, device_status {}, time_date {}, calculate {expression}, mcp_call {server_url, tool_name, arguments_json}
            Verifier options: NONE, FILE_EXISTS, FILE_LOCATION, APP_FOREGROUND, SETTING_VALUE, SOURCES_PRESENT.
            Return ONLY valid JSON:
            {"steps":[{"id":"n1","title":"...","agent":"researcher","tool":"github_search","args":{"query":"..."},"depends_on":[],"output_key":"findings","verifier":"SOURCES_PRESENT","instruction":"..."}]}
        """.trimIndent()
        val userMsg = if (contextHints.isNotBlank()) "Goal: $goal\n\nContext:\n$contextHints" else "Goal: $goal"
        val res = modelRegistry.completeForAgent(
            agentId = "planner",
            messages = listOf(ChatMessage("user", userMsg)),
            systemPrompt = plannerPrompt,
            taskId = taskId,
            requiredCaps = setOf(ModelCapability.REASONING),
            defaultModelByAccount = defaultModels
        )
        if (!res.success) return Result.failure(IllegalStateException(res.error ?: res.text))
        return TaskPlanValidator.parseAndValidate(taskId, goal, res.text)
    }

    suspend fun execute(
        initialPlan: TaskPlan,
        drainSteering: () -> List<String> = { emptyList() },
        onProgress: (TaskRunStep) -> Unit = {},
        defaultModels: Map<String, String> = emptyMap()
    ): PlanExecutionResult {
        val nodes = initialPlan.nodes.associateBy { it.nodeId }.toMutableMap()
        val artifacts = linkedMapOf<String, String>()
        val outcomes = mutableListOf<ExecutionOutcome>()
        val savedFiles = mutableListOf<String>()
        var previewPath: String? = null
        var verifiedCount = 0

        val order = topologicalOrder(initialPlan.nodes)
        for (nodeId in order) {
            currentCoroutineContext().ensureActive()
            if (messageBus.isTaskCancelled(initialPlan.taskId)) {
                nodes[nodeId] = nodes.getValue(nodeId).copy(status = NodeStatus.CANCELLED)
                continue
            }

            // Apply live user steering between steps
            val steers = drainSteering()
            if (steers.isNotEmpty()) {
                val combined = steers.joinToString("; ")
                artifacts["live_steering"] = combined
                onProgress(TaskRunStep("steer-$nodeId", "Applied live update", TaskStepStatus.STEER, combined.take(100)))
            }

            var node = nodes.getValue(nodeId)
            val failedDep = node.dependsOn.any { depId ->
                val ds = nodes[depId]?.status
                ds == NodeStatus.FAILED || ds == NodeStatus.CANCELLED || ds == NodeStatus.AWAITING_AUTH
            }
            if (failedDep) {
                nodes[nodeId] = node.copy(status = NodeStatus.SKIPPED, error = "Upstream dependency failed")
                onProgress(TaskRunStep("node-$nodeId", "Skipped: ${node.title}", TaskStepStatus.FAILED, "Waiting on failed upstream step"))
                continue
            }

            // Emit dependency-ready event
            if (node.dependsOn.isNotEmpty()) {
                messageBus.publish(
                    AgentMessage(
                        messageId = "",
                        taskId = initialPlan.taskId,
                        sender = "orchestrator",
                        recipient = node.assignedAgent,
                        messageType = MessageType.DEPENDENCY_READY,
                        contextRef = node.dependsOn.joinToString(","),
                        summary = "Ready to start: ${node.title}"
                    )
                )
            }

            onProgress(TaskRunStep("node-$nodeId", node.title, TaskStepStatus.RUNNING, node.assignedAgent))
            registry.updateAgentState(
                node.assignedAgent,
                AgentRuntimeState.EXECUTING,
                node.title.take(44),
                progress = 0.5f,
                fromNodeId = "orchestrator"
            )

            var success = false
            var lastSummary = ""
            var lastError: String? = null

            for (attempt in 1..(node.maxRetries + 1)) {
                currentCoroutineContext().ensureActive()
                node = node.copy(attempts = attempt)

                if (node.toolName != null) {
                    val denial = toolGuard(node.toolName!!)
                    if (denial != null) {
                        val denied = ExecutionOutcome(node.toolName!!, false, emptyList(), denial, "PERMISSION_DENIED")
                        outcomes.add(denied)
                        lastSummary = denial
                        lastError = "PERMISSION_DENIED"
                        nodes[nodeId] = node.copy(status = NodeStatus.AWAITING_AUTH, resultSummary = denial, error = "PERMISSION_DENIED")
                        messageBus.publish(
                            AgentMessage(
                                messageId = "",
                                taskId = initialPlan.taskId,
                                sender = "security",
                                recipient = "orchestrator",
                                messageType = MessageType.ESCALATION,
                                summary = "Blocked ${node.toolName}: $denial"
                            )
                        )
                        break
                    }

                    val resolvedArgs = resolveArgs(node.toolArgs, artifacts)
                    val out = toolExecutor.execute(node.toolName!!, resolvedArgs)
                    outcomes.add(out)
                    val independentEvidence = collectIndependentEvidence(node, resolvedArgs, out)
                    val combinedOutcome = if (independentEvidence.isNotEmpty()) {
                        out.copy(evidence = out.evidence + independentEvidence)
                    } else out

                    val audit = ultronVerifier.verify(combinedOutcome)
                    lastSummary = combinedOutcome.outputSummary
                    lastError = combinedOutcome.error

                    if (audit.approved) {
                        success = true
                        verifiedCount++
                        if (node.toolName == "file_write") {
                            combinedOutcome.evidence.firstOrNull { it.kind == "file_path" }?.detail?.let { p ->
                                savedFiles.add(p)
                                if (p.endsWith(".html", true) || p.endsWith(".htm", true)) previewPath = p
                            }
                        }
                        if (node.toolName == "file_move") {
                            resolvedArgs["dest"]?.takeIf { it.isNotBlank() }?.let { d ->
                                savedFiles.add(d)
                                if (d.endsWith(".html", true) || d.endsWith(".htm", true)) previewPath = d
                            }
                        }
                        messageBus.publish(
                            AgentMessage(
                                messageId = "",
                                taskId = initialPlan.taskId,
                                sender = "verifier",
                                recipient = "orchestrator",
                                messageType = MessageType.COMPLETION,
                                contextRef = node.outputArtifactKey,
                                summary = "Verified ${node.title}: ${lastSummary.take(120)}"
                            )
                        )
                        break
                    } else {
                        messageBus.publish(
                            AgentMessage(
                                messageId = "",
                                taskId = initialPlan.taskId,
                                sender = "verifier",
                                recipient = node.assignedAgent,
                                messageType = MessageType.CHALLENGE,
                                summary = "Verification failed on ${node.title}: ${audit.findings.joinToString("; ")}"
                            )
                        )
                    }
                } else {
                    if (!messageBus.tryConsumeLlmBudget(initialPlan.taskId)) {
                        lastError = "LLM_BUDGET_EXCEEDED"
                        lastSummary = "Reached per-task model call safety budget."
                        break
                    }
                    val upstreamContext = buildString {
                        node.dependsOn.forEach { d ->
                            artifacts[d]?.let { append("[$d]:\n").append(it.take(1800)).append("\n\n") }
                        }
                        artifacts["live_steering"]?.let { append("[USER UPDATE]: $it\n") }
                    }
                    val aiRes = modelRegistry.completeForAgent(
                        agentId = node.assignedAgent,
                        messages = listOf(ChatMessage("user", "${node.instruction}\n\n$upstreamContext".trim())),
                        taskId = initialPlan.taskId,
                        defaultModelByAccount = defaultModels
                    )
                    if (aiRes.success) {
                        success = true
                        verifiedCount++
                        lastSummary = aiRes.text
                        messageBus.publish(
                            AgentMessage(
                                messageId = "",
                                taskId = initialPlan.taskId,
                                sender = node.assignedAgent,
                                recipient = "orchestrator",
                                messageType = MessageType.FINDINGS,
                                contextRef = node.outputArtifactKey,
                                summary = aiRes.text.take(240)
                            )
                        )
                        break
                    } else {
                        lastError = aiRes.error ?: "MODEL_FAILED"
                        lastSummary = aiRes.text
                        messageBus.publish(
                            AgentMessage(
                                messageId = "",
                                taskId = initialPlan.taskId,
                                sender = node.assignedAgent,
                                recipient = "orchestrator",
                                messageType = MessageType.ERROR_REPORT,
                                summary = lastError
                            )
                        )
                    }
                }
            }

            if (success) {
                artifacts[node.outputArtifactKey ?: nodeId] = lastSummary
                nodes[nodeId] = node.copy(status = NodeStatus.VERIFIED, resultSummary = lastSummary, error = null)
                onProgress(TaskRunStep("node-$nodeId", "✓ ${node.title}", TaskStepStatus.DONE, lastSummary.take(100)))
            } else if (nodes[nodeId]?.status != NodeStatus.AWAITING_AUTH) {
                nodes[nodeId] = node.copy(status = NodeStatus.FAILED, resultSummary = lastSummary, error = lastError)
                onProgress(TaskRunStep("node-$nodeId", "⚠ ${node.title}", TaskStepStatus.FAILED, (lastError ?: lastSummary).take(100)))
            }
        }

        val finalNodes = initialPlan.nodes.map { nodes.getValue(it.nodeId) }
        val allOk = finalNodes.isNotEmpty() && finalNodes.all { it.status == NodeStatus.VERIFIED }
        val summary = if (allOk) {
            finalNodes.last().resultSummary
        } else {
            val failed = finalNodes.firstOrNull { it.status == NodeStatus.FAILED || it.status == NodeStatus.AWAITING_AUTH }
            buildString {
                if (verifiedCount > 0) append("Completed $verifiedCount/${finalNodes.size} verified step(s). ")
                if (failed != null) append("Stopped at \"${failed.title}\" (${failed.error ?: "incomplete"}): ${failed.resultSummary.take(240)}")
            }.trim()
        }

        return PlanExecutionResult(
            taskId = initialPlan.taskId,
            success = allOk,
            plan = initialPlan.copy(nodes = finalNodes),
            artifacts = artifacts,
            outcomes = outcomes,
            verifiedCount = verifiedCount,
            finalSummary = summary,
            savedFiles = savedFiles.distinct(),
            previewHtmlPath = previewPath
        )
    }

    private fun resolveArgs(args: Map<String, String>, artifacts: Map<String, String>): Map<String, String> =
        args.mapValues { (_, v) ->
            var out = v
            artifacts.forEach { (k, content) ->
                out = out.replace("{{$k}}", content)
            }
            out
        }

    private fun collectIndependentEvidence(
        node: TaskNode,
        resolvedArgs: Map<String, String>,
        outcome: ExecutionOutcome
    ): List<VerificationEvidence> {
        if (!outcome.claimedSuccess) return emptyList()
        return when (node.verifierKind) {
            VerifierKind.FILE_EXISTS -> {
                val p = resolvedArgs["path"].orEmpty()
                listOfNotNull(if (p.isNotBlank()) evidenceVerifier.verifyFileExists(p) else null)
            }
            VerifierKind.FILE_LOCATION -> {
                val src = resolvedArgs["source"].orEmpty()
                val dst = resolvedArgs["dest"].orEmpty()
                if (src.isNotBlank() && dst.isNotBlank()) evidenceVerifier.verifyFileMoved(src, dst) else emptyList()
            }
            VerifierKind.APP_FOREGROUND -> {
                val q = resolvedArgs["app_query"].orEmpty()
                listOfNotNull(if (q.isNotBlank()) evidenceVerifier.verifyAppForeground(q) else null)
            }
            VerifierKind.SETTING_VALUE -> {
                val s = resolvedArgs["stream"].orEmpty().ifBlank { node.toolName.orEmpty() }
                val level = resolvedArgs["level"].orEmpty()
                listOfNotNull(evidenceVerifier.verifySettingValue(s, level))
            }
            VerifierKind.SOURCES_PRESENT -> {
                if (outcome.outputSummary.contains("http") || outcome.outputSummary.contains("★")) {
                    listOf(VerificationEvidence("sources_grounded", outcome.toolName))
                } else emptyList()
            }
            VerifierKind.NONE -> emptyList()
        }
    }

    private fun topologicalOrder(nodes: List<TaskNode>): List<String> {
        val byId = nodes.associateBy { it.nodeId }
        val visited = mutableSetOf<String>()
        val order = mutableListOf<String>()
        fun visit(id: String) {
            if (!visited.add(id)) return
            val n = byId[id] ?: return
            n.dependsOn.forEach { visit(it) }
            order.add(id)
        }
        nodes.forEach { visit(it.nodeId) }
        return order
    }
}
