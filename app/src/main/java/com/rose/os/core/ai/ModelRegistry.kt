package com.rose.os.core.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ModelCapability {
    TEXT,
    REASONING,
    TOOL_CALLING,
    CODING,
    VISION,
    LONG_CONTEXT,
    FAST_LATENCY
}

enum class CapabilityConfidence {
    VERIFIED_LIVE,
    PROVIDER_METADATA,
    HEURISTIC,
    UNKNOWN
}

/** Opaque pointer to an API key stored strictly inside SecureKeyVault — never holds a raw secret. */
@JvmInline
value class VaultKeyRef(val alias: String)

data class ProviderAccount(
    val accountId: String,
    val displayName: String,
    val type: AiProviderType,
    val baseUrl: String,
    val apiKeyRef: VaultKeyRef,
    val enabled: Boolean = true,
    val isFreeTier: Boolean = true,
    val discoveredModels: List<String> = emptyList(),
    val lastHealthStatus: String = "UNTESTED",
    val lastCheckedMs: Long = 0L,
    val hasApiKey: Boolean = true
)

data class ModelTarget(
    val accountId: String,
    val modelId: String
) {
    val label: String get() = "$accountId:$modelId"
}

data class ContextPolicy(
    val maxHistoryMessages: Int = 8,
    val maxContextChars: Int = 14_000,
    val includeMemories: Boolean = true,
    val includeLearnedApps: Boolean = false,
    val includeActiveSkills: Boolean = true
)

data class TimeoutPolicy(
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 45_000,
    val maxRetries: Int = 1,
    val retryBackoffMs: Long = 700L
)

data class AgentModelConfig(
    val agentId: String,
    val primaryTarget: ModelTarget? = null,
    val fallbackTargets: List<ModelTarget> = emptyList(),
    val systemInstructions: String = "",
    val temperature: Float? = 0.4f,
    val maxOutputTokens: Int? = 2048,
    val contextPolicy: ContextPolicy = ContextPolicy(),
    val timeoutPolicy: TimeoutPolicy = TimeoutPolicy(),
    val requiredCapabilities: Set<ModelCapability> = setOf(ModelCapability.TEXT),
    val allowGlobalFallback: Boolean = true
)

data class ModelRoutingEvent(
    val id: Long = 0L,
    val taskId: String? = null,
    val agentId: String,
    val primaryTarget: String?,
    val usedTarget: String,
    val isFallback: Boolean,
    val fallbackReason: String? = null,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val actualModel: String = "",
    val totalTokens: Int = 0
)

data class SpecialistModelSpec(
    val agentId: String,
    val displayName: String,
    val description: String,
    val defaults: AgentModelConfig
)

/**
 * Central non-secret registry mapping specialist agents to provider accounts, models,
 * sampling params, context policies, fallback chains, and recorded fallback audit events.
 * Raw API keys are resolved exclusively at HTTP dispatch time via [secretResolver].
 */
class ModelRegistry(
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val secretResolver: (VaultKeyRef) -> String,
    private val onRoutingEvent: (ModelRoutingEvent) -> Unit = {}
) {
    private val lock = Any()
    private val accounts = linkedMapOf<String, ProviderAccount>()
    private val agentConfigs = linkedMapOf<String, AgentModelConfig>()
    private val routingEvents = ArrayDeque<ModelRoutingEvent>()
    private val _accountsFlow = MutableStateFlow<List<ProviderAccount>>(emptyList())
    val accountsFlow: StateFlow<List<ProviderAccount>> = _accountsFlow.asStateFlow()

    private val _agentConfigsFlow = MutableStateFlow<Map<String, AgentModelConfig>>(emptyMap())
    val agentConfigsFlow: StateFlow<Map<String, AgentModelConfig>> = _agentConfigsFlow.asStateFlow()

    private val _routingLogsFlow = MutableStateFlow<List<ModelRoutingEvent>>(emptyList())
    val routingLogsFlow: StateFlow<List<ModelRoutingEvent>> = _routingLogsFlow.asStateFlow()

    @Volatile
    var globalDefaultAccountId: String? = null

    @Volatile
    var banditRouter: BanditModelRouter? = null

    @Volatile
    var onAccountRateLimited: ((accountId: String, cooldownUntilMs: Long) -> Unit)? = null

    @Volatile
    var accountCooldownProvider: ((accountId: String) -> Long)? = null

    @Volatile
    var nowMsProvider: () -> Long = { System.currentTimeMillis() }

    init {
        defaultSpecialists().forEach { spec ->
            agentConfigs[spec.agentId] = spec.defaults
        }
        publishLocked()
    }

    private fun publishLocked() {
        _accountsFlow.value = accounts.values.toList()
        _agentConfigsFlow.value = agentConfigs.toMap()
        _routingLogsFlow.value = routingEvents.toList().asReversed()
    }

    fun replaceAccounts(list: List<ProviderAccount>) {
        synchronized(lock) {
            accounts.clear()
            list.forEach { accounts[it.accountId] = it }
            publishLocked()
        }
    }

    fun upsertAccount(account: ProviderAccount) {
        synchronized(lock) {
            accounts[account.accountId] = account
            publishLocked()
        }
    }

    fun listAccounts(): List<ProviderAccount> = synchronized(lock) { accounts.values.toList() }

    fun getAccount(accountId: String): ProviderAccount? = synchronized(lock) { accounts[accountId] }

    fun replaceAgentConfigs(configs: List<AgentModelConfig>) {
        synchronized(lock) {
            defaultSpecialists().forEach { spec ->
                agentConfigs[spec.agentId] = spec.defaults
            }
            configs.forEach { cfg -> agentConfigs[cfg.agentId] = cfg }
            publishLocked()
        }
    }

    fun setAgentConfig(config: AgentModelConfig) {
        synchronized(lock) {
            agentConfigs[config.agentId] = config
            publishLocked()
        }
    }

    fun getAgentConfig(agentId: String): AgentModelConfig = synchronized(lock) {
        agentConfigs[agentId]
            ?: defaultSpecialists().firstOrNull { it.agentId == agentId }?.defaults
            ?: AgentModelConfig(agentId = agentId)
    }

    fun resetAgentConfig(agentId: String) {
        val def = defaultSpecialists().firstOrNull { it.agentId == agentId }?.defaults ?: return
        setAgentConfig(def)
    }

    fun replaceRoutingLogs(logs: List<ModelRoutingEvent>) {
        synchronized(lock) {
            routingEvents.clear()
            logs.sortedBy { it.timestampMs }.takeLast(MAX_LOG_ENTRIES).forEach { routingEvents.addLast(it) }
            publishLocked()
        }
    }

    fun recordEvent(event: ModelRoutingEvent) {
        synchronized(lock) {
            routingEvents.addLast(event)
            while (routingEvents.size > MAX_LOG_ENTRIES) routingEvents.removeFirst()
            publishLocked()
        }
        onRoutingEvent(event)
    }

    fun fallbackCount(): Int = synchronized(lock) { routingEvents.count { it.isFallback } }

    fun lastEventForAgent(agentId: String): ModelRoutingEvent? =
        synchronized(lock) { routingEvents.lastOrNull { it.agentId == agentId } }

    fun routingEventsForTask(taskId: String): List<ModelRoutingEvent> =
        synchronized(lock) { routingEvents.filter { it.taskId == taskId } }

    /**
     * Resolves ordered candidate targets for [agentId]:
     * 1. Agent's explicit primaryTarget
     * 2. Agent's explicit fallbackTargets
     * 3. Global enabled accounts (if allowGlobalFallback is true), sorted by capability match + default preference
     */
    fun resolveCandidates(
        agentId: String,
        requiredCaps: Set<ModelCapability> = emptySet(),
        defaultModelByAccount: Map<String, String> = emptyMap()
    ): List<Pair<ProviderAccount, String>> {
        val cfg = getAgentConfig(agentId)
        val effectiveCaps = requiredCaps.ifEmpty { cfg.requiredCapabilities }
        val result = mutableListOf<Pair<ProviderAccount, String>>()
        val seen = mutableSetOf<String>()

        fun addCandidate(acct: ProviderAccount?, rawModel: String?) {
            if (acct == null || !acct.enabled) return
            val model = AiSanitizer.cleanModelId(rawModel.orEmpty())
            if (model.isBlank()) return
            val key = "${acct.accountId}:$model"
            if (seen.add(key)) result.add(acct to model)
        }

        cfg.primaryTarget?.let { t -> addCandidate(getAccount(t.accountId), t.modelId) }
        cfg.fallbackTargets.forEach { t -> addCandidate(getAccount(t.accountId), t.modelId) }

        if (cfg.allowGlobalFallback) {
            val allAccts = listAccounts()
                .filter { it.enabled && it.hasApiKey }
                .sortedWith(
                    compareByDescending<ProviderAccount> { it.accountId == globalDefaultAccountId }
                        .thenByDescending { ModelCapability.VISION in effectiveCaps && it.type == AiProviderType.GEMINI_REST }
                        .thenBy { it.accountId }
                )
            allAccts.forEach { acct ->
                val preferredModel = defaultModelByAccount[acct.accountId]
                    ?: acct.discoveredModels.firstOrNull { m ->
                        if (ModelCapability.VISION in effectiveCaps) isLikelyVisionModel(m) else true
                    }
                    ?: acct.discoveredModels.firstOrNull()
                addCandidate(acct, preferredModel)
            }
        }
        val taskClass = com.rose.os.core.memory.TaskClass.fromAgentId(agentId)
        return banditRouter?.rankFallbacks(taskClass, result) ?: result
    }

    /**
     * Dispatches a completion request strictly using the agent's bound model config & fallback chain.
     * Raw API keys stay strictly inside this method scope and never leave ModelRegistry.
     */
    suspend fun completeForAgent(
        agentId: String,
        messages: List<ChatMessage>,
        systemPrompt: String? = null,
        taskId: String? = null,
        requiredCaps: Set<ModelCapability> = emptySet(),
        defaultModelByAccount: Map<String, String> = emptyMap(),
        attemptBudgetCounter: (() -> Boolean)? = null
    ): AiCompletionResult {
        val cfg = getAgentConfig(agentId)
        val taskClass = com.rose.os.core.memory.TaskClass.fromAgentId(agentId)
        val now = nowMsProvider()
        val candidates = resolveCandidates(agentId, requiredCaps, defaultModelByAccount)
            .filter { (acct, _) -> acct.hasApiKey && secretResolver(acct.apiKeyRef).isNotBlank() }

        if (candidates.isEmpty()) {
            return AiCompletionResult(
                success = false,
                text = "No cloud AI provider is connected yet. Open Studio → AI Brain, paste any free API key (OpenRouter, Gemini, Groq, or NVIDIA), and tap Smart Connect.",
                error = "NO_PROVIDER_CONFIGURED"
            )
        }

        val effectiveSys = buildString {
            if (!cfg.systemInstructions.isBlank()) append(cfg.systemInstructions.trim())
            if (!systemPrompt.isNullOrBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(systemPrompt.trim())
            }
        }.ifBlank { null }

        val boundedMessages = trimMessages(messages, cfg.contextPolicy)
        val primaryLabel = (cfg.primaryTarget?.label) ?: "${candidates.first().first.accountId}:${candidates.first().second}"
        val failedAuthAccounts = mutableSetOf<String>()
        var firstFailureReason: String? = null
        var budgetExhausted = false
        val errors = mutableListOf<String>()

        for ((idx, pair) in candidates.withIndex()) {
            val (acct, modelId) = pair
            if (acct.accountId in failedAuthAccounts) continue
            val cooldownUntil = accountCooldownProvider?.invoke(acct.accountId) ?: 0L
            if (cooldownUntil > now) {
                errors.add("${acct.displayName} [$modelId]: skipped (rate-limit cooldown)")
                if (firstFailureReason == null) firstFailureReason = "RATE_LIMIT_COOLDOWN"
                continue
            }
            val apiKey = AiSanitizer.cleanApiKey(secretResolver(acct.apiKeyRef))
            if (apiKey.isBlank()) continue

            if (attemptBudgetCounter != null && !attemptBudgetCounter()) {
                budgetExhausted = true
                break
            }

            val tempConfig = AiProviderConfig(
                id = acct.accountId,
                displayName = acct.displayName,
                type = acct.type,
                baseUrl = acct.baseUrl,
                model = modelId,
                apiKey = apiKey,
                isFreeTier = acct.isFreeTier,
                priority = idx,
                enabled = acct.enabled
            )

            var res = AiRouter(listOf(tempConfig), transport).complete(
                messages = boundedMessages,
                systemPrompt = effectiveSys,
                temperature = cfg.temperature,
                maxOutputTokens = cfg.maxOutputTokens
            )
            // Single transient retry on overload/timeout if configured & within HTTP budget
            if (!res.success && cfg.timeoutPolicy.maxRetries > 0 && res.httpCode in setOf(0, 502, 503, 504)) {
                if (attemptBudgetCounter == null || attemptBudgetCounter()) {
                    res = AiRouter(listOf(tempConfig), transport).complete(
                        messages = boundedMessages,
                        systemPrompt = effectiveSys,
                        temperature = cfg.temperature,
                        maxOutputTokens = cfg.maxOutputTokens
                    )
                } else {
                    budgetExhausted = true
                }
            }

            if (res.success) {
                val usedLabel = "${acct.accountId}:$modelId"
                val isFallback = usedLabel != primaryLabel
                val actualUsed = res.actualModel?.ifBlank { modelId } ?: modelId
                banditRouter?.recordOutcome(acct.accountId, modelId, taskClass, true, res.latencyMs, res.totalTokens)
                recordEvent(
                    ModelRoutingEvent(
                        taskId = taskId,
                        agentId = agentId,
                        primaryTarget = primaryLabel,
                        usedTarget = usedLabel,
                        isFallback = isFallback,
                        fallbackReason = if (isFallback) firstFailureReason else null,
                        httpCode = res.httpCode,
                        latencyMs = res.latencyMs,
                        actualModel = actualUsed,
                        totalTokens = res.totalTokens
                    )
                )
                return res.copy(
                    fallbackUsed = isFallback,
                    primaryModel = primaryLabel,
                    fallbackReason = if (isFallback) firstFailureReason else null
                )
            }

            banditRouter?.recordOutcome(acct.accountId, modelId, taskClass, false, res.latencyMs, res.totalTokens)
            if (res.httpCode == 429) {
                val waitSec = if (res.retryAfterSeconds > 0L) res.retryAfterSeconds else 3600L
                onAccountRateLimited?.invoke(acct.accountId, nowMsProvider() + (waitSec * 1000L))
            }
            if (firstFailureReason == null) firstFailureReason = res.error ?: "HTTP ${res.httpCode}"
            errors.add("${acct.displayName} [$modelId]: ${res.error}")
            if (res.httpCode == 401 || res.httpCode == 403) {
                failedAuthAccounts.add(acct.accountId)
            }
            if (budgetExhausted) break
        }

        val lastLabel = "${candidates.last().first.accountId}:${candidates.last().second}"
        val finalErr = if (budgetExhausted) "HTTP_BUDGET_EXCEEDED" else "ALL_PROVIDERS_FAILED"
        recordEvent(
            ModelRoutingEvent(
                taskId = taskId,
                agentId = agentId,
                primaryTarget = primaryLabel,
                usedTarget = lastLabel,
                isFallback = true,
                fallbackReason = if (budgetExhausted) "HTTP_BUDGET_EXCEEDED" else (firstFailureReason ?: "ALL_PROVIDERS_FAILED"),
                httpCode = 0,
                latencyMs = 0L
            )
        )
        return AiCompletionResult(
            success = false,
            text = if (budgetExhausted) "Reached HTTP-attempt safety budget before completing request." else "Could not connect to any configured AI model.\n\n" + errors.joinToString("\n• ", prefix = "• "),
            error = finalErr,
            primaryModel = primaryLabel,
            fallbackReason = firstFailureReason ?: finalErr
        )
    }

    suspend fun analyzeImageForVisionAgent(
        prompt: String,
        base64Jpeg: String,
        mimeType: String = "image/jpeg",
        taskId: String? = null,
        defaultModelByAccount: Map<String, String> = emptyMap()
    ): AiCompletionResult {
        val candidates = resolveCandidates("vision", setOf(ModelCapability.VISION), defaultModelByAccount)
            .filter { (acct, _) -> secretResolver(acct.apiKeyRef).isNotBlank() }
        if (candidates.isEmpty()) {
            return AiCompletionResult(
                success = false,
                text = "Connect a free Gemini, OpenRouter, or Groq key in Studio → AI Brain to analyze images.",
                error = "NO_PROVIDER_CONFIGURED"
            )
        }
        val primaryLabel = "${candidates.first().first.accountId}:${candidates.first().second}"
        val errors = mutableListOf<String>()
        var firstErr: String? = null
        val failedAuth = mutableSetOf<String>()

        for ((acct, modelId) in candidates) {
            if (acct.accountId in failedAuth) continue
            val apiKey = AiSanitizer.cleanApiKey(secretResolver(acct.apiKeyRef))
            if (apiKey.isBlank()) continue
            val cfg = AiProviderConfig(
                id = acct.accountId,
                displayName = acct.displayName,
                type = acct.type,
                baseUrl = acct.baseUrl,
                model = modelId,
                apiKey = apiKey
            )
            val res = AiRouter(listOf(cfg), transport).analyzeImage(prompt, base64Jpeg, mimeType)
            if (res.success) {
                val usedLabel = "${acct.accountId}:$modelId"
                val isFallback = usedLabel != primaryLabel
                recordEvent(
                    ModelRoutingEvent(
                        taskId = taskId,
                        agentId = "vision",
                        primaryTarget = primaryLabel,
                        usedTarget = usedLabel,
                        isFallback = isFallback,
                        fallbackReason = if (isFallback) firstErr else null,
                        httpCode = res.httpCode,
                        latencyMs = res.latencyMs
                    )
                )
                return res.copy(fallbackUsed = isFallback, primaryModel = primaryLabel, fallbackReason = if (isFallback) firstErr else null)
            }
            if (firstErr == null) firstErr = res.error
            errors.add("${acct.displayName} [$modelId]: ${res.error}")
            if (res.httpCode == 401 || res.httpCode == 403) failedAuth.add(acct.accountId)
        }
        return AiCompletionResult(
            success = false,
            text = "Vision analysis failed across configured models.\n\n" + errors.joinToString("\n• ", prefix = "• "),
            error = "VISION_FAILED",
            primaryModel = primaryLabel,
            fallbackReason = firstErr
        )
    }

    private fun trimMessages(messages: List<ChatMessage>, policy: ContextPolicy): List<ChatMessage> {
        val recent = messages.takeLast(policy.maxHistoryMessages.coerceAtLeast(1))
        var chars = 0
        val out = ArrayDeque<ChatMessage>()
        for (msg in recent.asReversed()) {
            if (out.isNotEmpty() && chars + msg.content.length > policy.maxContextChars) break
            out.addFirst(msg)
            chars += msg.content.length
        }
        return if (out.isEmpty() && messages.isNotEmpty()) listOf(messages.last()) else out.toList()
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 500
        private val visionHints = listOf("vision", "vl", "gemma-4", "qwen3.8", "gemini-helium", "gemini-3.8", "gemini-3.5", "llama-4", "pixtral", "4o")

        fun isLikelyVisionModel(modelId: String): Boolean {
            val lower = modelId.lowercase()
            return visionHints.any { lower.contains(it) }
        }

        fun defaultSpecialists(): List<SpecialistModelSpec> = listOf(
            SpecialistModelSpec(
                agentId = "planner",
                displayName = "Planner",
                description = "Multi-step DAG decomposition, dependencies, and dynamic replanning.",
                defaults = AgentModelConfig(
                    agentId = "planner",
                    systemInstructions = "You are ROSE's internal strategic planner. Decompose goals into clear, minimal, dependency-ordered steps. Output strictly structured plans when requested.",
                    temperature = 0.25f,
                    maxOutputTokens = 2048,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 8, maxContextChars = 16_000, includeMemories = true, includeActiveSkills = true),
                    requiredCapabilities = setOf(ModelCapability.REASONING, ModelCapability.TOOL_CALLING)
                )
            ),
            SpecialistModelSpec(
                agentId = "researcher",
                displayName = "Researcher",
                description = "Discovery, comparisons, fact extraction, and source-verified synthesis.",
                defaults = AgentModelConfig(
                    agentId = "researcher",
                    systemInstructions = "You are ROSE's internal research specialist. Ground every factual claim and URL strictly in supplied tool results. Flag uncertainty clearly.",
                    temperature = 0.30f,
                    maxOutputTokens = 2048,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 6, maxContextChars = 18_000, includeMemories = false, includeActiveSkills = true),
                    requiredCapabilities = setOf(ModelCapability.REASONING, ModelCapability.TOOL_CALLING)
                )
            ),
            SpecialistModelSpec(
                agentId = "coder",
                displayName = "Coder",
                description = "HTML/CSS/JS/Kotlin/script generation, debugging, and Termux diffs.",
                defaults = AgentModelConfig(
                    agentId = "coder",
                    systemInstructions = "You are ROSE's internal software engineer. Write clean, complete, runnable code without placeholders or truncated sections.",
                    temperature = 0.15f,
                    maxOutputTokens = 4096,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 6, maxContextChars = 20_000, includeMemories = true, includeActiveSkills = true),
                    requiredCapabilities = setOf(ModelCapability.CODING)
                )
            ),
            SpecialistModelSpec(
                agentId = "automation",
                displayName = "Automation",
                description = "Fast device control, Accessibility actions, media, volume, and clipboard.",
                defaults = AgentModelConfig(
                    agentId = "automation",
                    systemInstructions = "You are ROSE's internal Android automation handler. Choose the minimal exact device tool and report real outcomes only.",
                    temperature = 0.10f,
                    maxOutputTokens = 1024,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 4, maxContextChars = 8_000, includeMemories = false, includeLearnedApps = true),
                    requiredCapabilities = setOf(ModelCapability.FAST_LATENCY, ModelCapability.TOOL_CALLING)
                )
            ),
            SpecialistModelSpec(
                agentId = "vision",
                displayName = "Vision",
                description = "Camera scenes and on-demand screen screenshot understanding.",
                defaults = AgentModelConfig(
                    agentId = "vision",
                    systemInstructions = "You are ROSE's internal vision specialist. Describe visible elements accurately and flag any obscured or unreadable areas.",
                    temperature = 0.25f,
                    maxOutputTokens = 1536,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 2, maxContextChars = 6_000, includeMemories = false),
                    requiredCapabilities = setOf(ModelCapability.VISION)
                )
            ),
            SpecialistModelSpec(
                agentId = "memory_docs",
                displayName = "Memory & Docs",
                description = "Structured memory, project documents, summaries, and organization.",
                defaults = AgentModelConfig(
                    agentId = "memory_docs",
                    systemInstructions = "You are ROSE's internal memory and documentation specialist. Organize information clearly and concisely without storing credentials.",
                    temperature = 0.35f,
                    maxOutputTokens = 2048,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 8, maxContextChars = 14_000, includeMemories = true),
                    requiredCapabilities = setOf(ModelCapability.TEXT, ModelCapability.LONG_CONTEXT)
                )
            ),
            SpecialistModelSpec(
                agentId = "security",
                displayName = "Security",
                description = "Risk audits, free-tier/license checks, and command safety reviews.",
                defaults = AgentModelConfig(
                    agentId = "security",
                    systemInstructions = "You are ROSE's internal security analyst. Identify risks, paid dependencies, missing licenses, and destructive actions strictly from evidence.",
                    temperature = 0.05f,
                    maxOutputTokens = 1024,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 4, maxContextChars = 12_000, includeMemories = false),
                    requiredCapabilities = setOf(ModelCapability.REASONING)
                )
            ),
            SpecialistModelSpec(
                agentId = "verifier",
                displayName = "Verifier",
                description = "Independent post-execution quality control and contradiction checking.",
                defaults = AgentModelConfig(
                    agentId = "verifier",
                    systemInstructions = "You are ROSE's internal quality verifier. Reject any claim lacking independent evidence. Check completeness against the user goal.",
                    temperature = 0.05f,
                    maxOutputTokens = 1024,
                    contextPolicy = ContextPolicy(maxHistoryMessages = 4, maxContextChars = 10_000, includeMemories = false),
                    requiredCapabilities = setOf(ModelCapability.REASONING, ModelCapability.FAST_LATENCY)
                )
            )
        )
    }
}
