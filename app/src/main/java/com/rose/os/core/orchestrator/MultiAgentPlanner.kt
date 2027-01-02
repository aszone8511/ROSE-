package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentMessage
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.MessageType
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelCapability
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ModelRoutingEvent
import com.rose.os.core.memory.ErrorClass
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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
    val maxRetries: Int = 2,
    val status: NodeStatus = NodeStatus.PENDING,
    val attempts: Int = 0,
    val resultSummary: String = "",
    val error: String? = null,
    val conditionExpr: String? = null,
    val lane: String? = null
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
    val previewHtmlPath: String? = null,
    val routingEvents: List<ModelRoutingEvent> = emptyList(),
    val totalTokens: Int = 0,
    val beliefStateSnapshot: Map<String, String> = emptyMap(),
    val errorClass: ErrorClass = ErrorClass.NONE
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
                val condition = obj.optString("condition").ifBlank { obj.optString("condition_expr") }
                    .trim().takeIf { it.isNotBlank() && it != "null" }
                val lane = obj.optString("lane").trim().takeIf { it.isNotBlank() && it != "null" }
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
                        instruction = obj.optString("instruction", obj.optString("title")),
                        conditionExpr = condition,
                        lane = lane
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
 * Lane-safe parallel DAG executor with AgentProg-lite SemanticTaskProgram + GlobalBeliefState,
 * GUI-PRA-lite deterministic ProcessRewardVerifier, synchronized progress emission, and
 * targeted error_class replanning (max 2 repairs, zero blind identical retries).
 */
class MultiAgentPlanExecutor(
    private val modelRegistry: ModelRegistry,
    private val messageBus: AgentMessageBus,
    private val registry: RoseEcosystemRegistry,
    private val toolExecutor: ToolExecutor,
    private val ultronVerifier: UltronVerifier = UltronVerifier(),
    private val evidenceVerifier: IndependentEvidenceVerifier = object : IndependentEvidenceVerifier {},
    private val toolGuard: (String) -> String? = { null },
    private val processVerifier: ProcessRewardVerifier = ProcessRewardVerifier(evidenceVerifier, modelRegistry),
    private val progressDispatcher: CoroutineDispatcher? = null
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
            Independent read/LLM/network/disjoint-file steps will run in parallel automatically.
            Available specialist agents: planner, researcher, coder, automation, vision, memory_docs, security, verifier.
            Available tools (optional per step):
            - github_search {query}, web_fetch {url}
            - file_write {path, content}, file_read {path}, file_list {}, file_mkdir {path}, file_move {source, dest}, preview_html {path}, downloads_search {query}
            - open_app {app_query}, browser_open {url}, read_screen {}, tap_element {target}, scroll_screen {}, scroll_back {}, type_text {text}, press_back {}, press_home {}
            - media_control {action}, volume_set {stream, level}, brightness_set {level}, share_content {text}, clipboard_read {}, clipboard_write {text}
            - remember_fact {fact}, recall_memory {}, device_status {}, time_date {}, calculate {expression}, mcp_call {server_url, tool_name, arguments_json}
            Verifier options: NONE, FILE_EXISTS, FILE_LOCATION, APP_FOREGROUND, SETTING_VALUE, SOURCES_PRESENT.
            Optional condition field: "!empty:<key>", "<key> == <val>", "<key> contains <val>".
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
        defaultModels: Map<String, String> = emptyMap(),
        program: SemanticTaskProgram = SemanticTaskProgram(initialPlan.goal)
    ): PlanExecutionResult {
        val stateLock = Any()
        val nodes = ConcurrentHashMap<String, TaskNode>()
        initialPlan.nodes.forEach { nodes[it.nodeId] = it }

        val artifacts = ConcurrentHashMap<String, String>()
        val outcomes = mutableListOf<ExecutionOutcome>()
        val savedFiles = mutableListOf<String>()
        val laneMutexes = ConcurrentHashMap<String, Mutex>()
        val verifiedCounter = AtomicInteger(0)
        val totalTokensCounter = AtomicInteger(0)
        var previewPath: String? = null
        var firstErrorClass: ErrorClass = ErrorClass.NONE

        suspend fun emitProgress(step: TaskRunStep) {
            if (progressDispatcher != null) {
                withContext(progressDispatcher) { onProgress(step) }
            } else {
                synchronized(stateLock) { onProgress(step) }
            }
        }

        fun resolveLanes(node: TaskNode, resolvedArgs: Map<String, String>): List<String> {
            if (!node.lane.isNullOrBlank()) return listOf(node.lane)
            return inferLanesForTool(node.toolName, resolvedArgs)
        }

        suspend fun <T> withSortedLaneLocks(lanes: List<String>, block: suspend () -> T): T {
            if (lanes.isEmpty()) return block()
            val sorted = lanes.distinct().sorted()
            suspend fun lockAt(idx: Int): T {
                if (idx >= sorted.size) return block()
                val mutex = laneMutexes.computeIfAbsent(sorted[idx]) { Mutex() }
                return mutex.withLock { lockAt(idx + 1) }
            }
            return lockAt(0)
        }

        val pending = initialPlan.nodes.map { it.nodeId }.toMutableSet()
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (messageBus.isTaskCancelled(initialPlan.taskId)) {
                pending.forEach { id -> nodes[id] = nodes.getValue(id).copy(status = NodeStatus.CANCELLED) }
                firstErrorClass = ErrorClass.USER_ABORT
                break
            }

            // Apply live user steering between waves
            val steers = drainSteering()
            if (steers.isNotEmpty()) {
                val combined = steers.joinToString("; ")
                artifacts["live_steering"] = combined
                program.setString("live_steering", combined)
                program.beliefState.observeAndCheckContradiction("user_steering", combined, "user", 1.0f)
                emitProgress(TaskRunStep("steer-${pending.size}", "Applied live update", TaskStepStatus.STEER, combined.take(100)))
            }

            // Skip nodes whose upstream dependency failed/cancelled/awaiting auth
            val newlySkipped = mutableListOf<String>()
            for (id in pending) {
                val node = nodes.getValue(id)
                val failedDep = node.dependsOn.any { depId ->
                    val ds = nodes[depId]?.status
                    ds == NodeStatus.FAILED || ds == NodeStatus.CANCELLED || ds == NodeStatus.AWAITING_AUTH
                }
                if (failedDep) {
                    nodes[id] = node.copy(status = NodeStatus.SKIPPED, error = "Upstream dependency failed")
                    emitProgress(TaskRunStep("node-$id", "Skipped: ${node.title}", TaskStepStatus.FAILED, "Waiting on failed upstream step"))
                    newlySkipped.add(id)
                }
            }
            pending.removeAll(newlySkipped.toSet())
            if (pending.isEmpty()) break

            // Wave of ready nodes whose dependencies are all VERIFIED or SKIPPED
            val ready = pending.filter { id ->
                val node = nodes.getValue(id)
                node.dependsOn.all { depId ->
                    val ds = nodes[depId]?.status
                    ds == NodeStatus.VERIFIED || ds == NodeStatus.SKIPPED
                }
            }
            if (ready.isEmpty()) {
                // Cycle safety net — shouldn't happen after TaskPlanValidator
                pending.forEach { id -> nodes[id] = nodes.getValue(id).copy(status = NodeStatus.FAILED, error = "Unresolved dependency") }
                break
            }
            pending.removeAll(ready.toSet())

            coroutineScope {
                ready.map { nodeId ->
                    async {
                        var node = nodes.getValue(nodeId)
                        // AgentProg-lite conditional branch guard
                        if (!node.conditionExpr.isNullOrBlank() && !program.evaluateCondition(node.conditionExpr)) {
                            nodes[nodeId] = node.copy(status = NodeStatus.SKIPPED, resultSummary = "Condition '${node.conditionExpr}' evaluated false")
                            emitProgress(TaskRunStep("node-$nodeId", "Skipped: ${node.title}", TaskStepStatus.DONE, "Condition false"))
                            return@async
                        }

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

                        emitProgress(TaskRunStep("node-$nodeId", node.title, TaskStepStatus.RUNNING, node.assignedAgent))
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
                        var lastErrorClass: ErrorClass = ErrorClass.NONE
                        var repairNote = ""
                        var currentArgs = node.toolArgs
                        val maxAttempts = (minOf(node.maxRetries, 2) + 1)

                        for (attempt in 1..maxAttempts) {
                            currentCoroutineContext().ensureActive()
                            node = node.copy(attempts = attempt)

                            if (node.toolName != null) {
                                val denial = toolGuard(node.toolName!!)
                                if (denial != null) {
                                    val denied = ExecutionOutcome(node.toolName!!, false, emptyList(), denial, "PERMISSION_DENIED")
                                    synchronized(stateLock) { outcomes.add(denied) }
                                    lastSummary = denial
                                    lastError = "PERMISSION_DENIED"
                                    lastErrorClass = ErrorClass.PERMISSION_MISSING
                                    synchronized(stateLock) {
                                        if (firstErrorClass == ErrorClass.NONE) firstErrorClass = lastErrorClass
                                    }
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

                                val resolvedArgs = resolveArgs(currentArgs, artifacts, program.snapshotStrings())
                                val lanes = resolveLanes(node, resolvedArgs)
                                val out = withSortedLaneLocks(lanes) {
                                    toolExecutor.execute(node.toolName!!, resolvedArgs)
                                }
                                synchronized(stateLock) { outcomes.add(out) }

                                val independentEvidence = collectIndependentEvidence(node, resolvedArgs, out)
                                val combinedOutcome = if (independentEvidence.isNotEmpty()) {
                                    out.copy(evidence = out.evidence + independentEvidence)
                                } else out

                                val ultronAudit = ultronVerifier.verify(combinedOutcome)
                                val pra = processVerifier.verifyOutcome(node, resolvedArgs, combinedOutcome, program.beliefState)
                                lastSummary = combinedOutcome.outputSummary
                                lastError = combinedOutcome.error
                                lastErrorClass = if (ultronAudit.approved && pra.approved) ErrorClass.NONE else pra.errorClass

                                if (ultronAudit.approved && pra.approved) {
                                    success = true
                                    verifiedCounter.incrementAndGet()
                                    synchronized(stateLock) {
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
                                    }
                                    messageBus.publish(
                                        AgentMessage(
                                            messageId = "",
                                            taskId = initialPlan.taskId,
                                            sender = "verifier",
                                            recipient = "orchestrator",
                                            messageType = MessageType.COMPLETION,
                                            contextRef = node.outputArtifactKey,
                                            summary = "Verified ${node.title}: ${pra.summary}"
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
                                            summary = "Verification failed (${lastErrorClass.name}) on ${node.title}: ${pra.summary}"
                                        )
                                    )
                                    // Targeted error_class replanning (never blindly retry unrecoverable permission/destructive blocks)
                                    if (lastErrorClass == ErrorClass.PERMISSION_MISSING ||
                                        lastErrorClass == ErrorClass.DESTRUCTIVE_BLOCKED ||
                                        lastErrorClass == ErrorClass.RATE_LIMITED ||
                                        lastErrorClass == ErrorClass.BUDGET_CAP
                                    ) {
                                        break
                                    }
                                    val repaired = applyTargetedToolRepair(node.toolName!!, currentArgs, lastError, lastSummary)
                                    if (repaired == null) break
                                    currentArgs = repaired
                                    program.beliefState.invalidate("step:$nodeId")
                                }
                            } else {
                                if (!messageBus.tryConsumeLlmBudget(initialPlan.taskId)) {
                                    lastError = "LLM_BUDGET_EXCEEDED"
                                    lastErrorClass = ErrorClass.BUDGET_CAP
                                    lastSummary = "Reached per-task model call safety budget."
                                    break
                                }
                                val upstreamContext = buildString {
                                    node.dependsOn.forEach { d ->
                                        artifacts[d]?.let { append("[$d]:\n").append(it.take(1800)).append("\n\n") }
                                    }
                                    val beliefCtx = program.beliefState.toPromptContext(600)
                                    if (beliefCtx.isNotBlank()) append(beliefCtx).append("\n\n")
                                    artifacts["live_steering"]?.let { append("[USER UPDATE]: $it\n") }
                                    if (repairNote.isNotBlank()) append("[REPAIR DIAGNOSIS]: $repairNote\n")
                                }
                                val aiRes = modelRegistry.completeForAgent(
                                    agentId = node.assignedAgent,
                                    messages = listOf(ChatMessage("user", "${node.instruction}\n\n$upstreamContext".trim())),
                                    taskId = initialPlan.taskId,
                                    defaultModelByAccount = defaultModels
                                )
                                totalTokensCounter.addAndGet(aiRes.totalTokens)
                                if (aiRes.success && aiRes.text.isNotBlank()) {
                                    success = true
                                    verifiedCounter.incrementAndGet()
                                    lastSummary = aiRes.text
                                    program.beliefState.put("artifact:${node.outputArtifactKey ?: nodeId}", aiRes.text.take(240), node.assignedAgent, 0.88f)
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
                                    lastErrorClass = ProcessRewardVerifier.classifyError(lastError, aiRes.text)
                                    lastSummary = aiRes.text
                                    repairNote = "Previous attempt failed ($lastError). Produce a concise, directly grounded response."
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
                                    if (lastErrorClass == ErrorClass.RATE_LIMITED || lastErrorClass == ErrorClass.BUDGET_CAP) {
                                        break
                                    }
                                }
                            }
                        }

                        if (success) {
                            val key = node.outputArtifactKey ?: nodeId
                            artifacts[key] = lastSummary
                            program.setString(key, lastSummary)
                            nodes[nodeId] = node.copy(status = NodeStatus.VERIFIED, resultSummary = lastSummary, error = null)
                            emitProgress(TaskRunStep("node-$nodeId", "✓ ${node.title}", TaskStepStatus.DONE, lastSummary.take(100)))
                        } else if (nodes[nodeId]?.status != NodeStatus.AWAITING_AUTH) {
                            synchronized(stateLock) {
                                if (firstErrorClass == ErrorClass.NONE) firstErrorClass = lastErrorClass
                            }
                            nodes[nodeId] = node.copy(status = NodeStatus.FAILED, resultSummary = lastSummary, error = lastError)
                            emitProgress(TaskRunStep("node-$nodeId", "⚠ ${node.title}", TaskStepStatus.FAILED, (lastError ?: lastSummary).take(100)))
                        }
                    }
                }.awaitAll()
            }
        }

        val finalNodes = initialPlan.nodes.map { nodes.getValue(it.nodeId) }
        val allOk = finalNodes.isNotEmpty() && finalNodes.all {
            it.status == NodeStatus.VERIFIED || it.status == NodeStatus.SKIPPED && it.error == null
        } && finalNodes.any { it.status == NodeStatus.VERIFIED }
        val verifiedCount = verifiedCounter.get()
        val summary = if (allOk) {
            finalNodes.lastOrNull { it.status == NodeStatus.VERIFIED }?.resultSummary.orEmpty()
        } else {
            val failed = finalNodes.firstOrNull { it.status == NodeStatus.FAILED || it.status == NodeStatus.AWAITING_AUTH }
            buildString {
                if (verifiedCount > 0) append("Completed $verifiedCount/${finalNodes.size} verified step(s). ")
                if (failed != null) append("Stopped at \"${failed.title}\" (${failed.error ?: "incomplete"}): ${failed.resultSummary.take(240)}")
            }.trim()
        }

        val routingEvents = modelRegistry.routingEventsForTask(initialPlan.taskId)
        val totalTokens = maxOf(totalTokensCounter.get(), routingEvents.sumOf { it.totalTokens })

        return PlanExecutionResult(
            taskId = initialPlan.taskId,
            success = allOk,
            plan = initialPlan.copy(nodes = finalNodes),
            artifacts = LinkedHashMap(artifacts),
            outcomes = synchronized(stateLock) { outcomes.toList() },
            verifiedCount = verifiedCount,
            finalSummary = summary,
            savedFiles = synchronized(stateLock) { savedFiles.distinct() },
            previewHtmlPath = synchronized(stateLock) { previewPath },
            routingEvents = routingEvents,
            totalTokens = totalTokens,
            beliefStateSnapshot = program.beliefState.snapshotActive(),
            errorClass = if (allOk) ErrorClass.NONE else firstErrorClass
        )
    }

    private fun applyTargetedToolRepair(
        toolName: String,
        args: Map<String, String>,
        errorCode: String?,
        detail: String
    ): Map<String, String>? {
        return when (toolName) {
            "open_app" -> {
                val q = args["app_query"].orEmpty().trim()
                val simplified = q.lowercase().removePrefix("the ").removePrefix("app ").trim()
                if (errorCode == "APP_NOT_FOUND" && simplified.isNotBlank() && simplified != q) {
                    args + ("app_query" to simplified)
                } else null
            }
            "file_write", "file_move" -> {
                val p = args["path"] ?: args["dest"] ?: return null
                val clean = p.trim().removePrefix("/")
                if (clean != p && clean.isNotBlank()) {
                    if (toolName == "file_write") args + ("path" to clean) else args + ("dest" to clean)
                } else null
            }
            "github_search" -> {
                val q = args["query"].orEmpty().trim()
                val shortQ = q.split(Regex("\\s+")).take(3).joinToString(" ")
                if (shortQ.isNotBlank() && shortQ != q && detail.isNotBlank()) args + ("query" to shortQ) else null
            }
            else -> null
        }
    }

    private fun inferLanesForTool(toolName: String?, args: Map<String, String>): List<String> {
        val tool = toolName?.lowercase()?.trim() ?: return emptyList()
        return when (tool) {
            "read_screen", "tap_element", "scroll_screen", "scroll_back", "type_text",
            "press_back", "press_home", "swipe_screen", "open_app", "screen_screenshot", "camera_vision" ->
                listOf(LANE_SCREEN_UI)
            "termux_run" -> listOf(LANE_TERMUX)
            "file_write", "file_read", "file_delete", "file_mkdir", "preview_html" -> {
                val path = args["path"].orEmpty().trim().lowercase().removePrefix("/")
                if (path.isNotBlank()) listOf("FILE_PATH:$path") else listOf("FILE_PATH:*")
            }
            "file_move" -> {
                val src = args["source"].orEmpty().trim().lowercase().removePrefix("/")
                val dst = args["dest"].orEmpty().trim().lowercase().removePrefix("/")
                buildList {
                    if (src.isNotBlank()) add("FILE_PATH:$src")
                    if (dst.isNotBlank()) add("FILE_PATH:$dst")
                }.ifEmpty { listOf("FILE_PATH:*") }
            }
            else -> emptyList() // Safe read/LLM/network tools execute concurrently
        }
    }

    private fun resolveArgs(
        args: Map<String, String>,
        artifacts: Map<String, String>,
        vars: Map<String, String>
    ): Map<String, String> =
        args.mapValues { (_, v) ->
            var out = v
            vars.forEach { (k, content) -> out = out.replace("{{$k}}", content) }
            artifacts.forEach { (k, content) -> out = out.replace("{{$k}}", content) }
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

    companion object {
        const val LANE_SCREEN_UI = "SCREEN_UI"
        const val LANE_TERMUX = "TERMUX"
    }
}
