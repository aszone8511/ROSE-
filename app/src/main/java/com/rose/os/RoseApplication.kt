package com.rose.os

import android.app.Application
import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AgentModelConfig
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.ai.UrlConnectionTransport
import com.rose.os.core.ai.VaultKeyRef
import com.rose.os.core.communication.RoseResponseComposer
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.orchestrator.ContextMemoryProvider
import com.rose.os.core.orchestrator.IndependentEvidenceVerifier
import com.rose.os.core.orchestrator.RoseOrchestrator
import com.rose.os.core.orchestrator.VerificationEvidence
import com.rose.os.core.proactive.ProactiveBriefEngine
import com.rose.os.core.proactive.ProactiveContext
import com.rose.os.core.proactive.ProactiveSuggestion
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.AndroidToolExecutor
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.storage.RoseDatabaseHelper
import com.rose.os.platform.storage.SecureKeyVault
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.platform.system.SystemControlBridge
import com.rose.os.platform.termux.TermuxBridge
import com.rose.os.platform.voice.VoiceEngine
import com.rose.os.platform.workspace.WorkspaceFileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar

class RoseApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var eventBus: AgentEventBus
        private set
    lateinit var messageBus: AgentMessageBus
        private set
    lateinit var registry: RoseEcosystemRegistry
        private set
    lateinit var db: RoseDatabaseHelper
        private set
    lateinit var vault: SecureKeyVault
        private set
    lateinit var modelRegistry: ModelRegistry
        private set
    lateinit var marketplace: CapabilityMarketplaceStore
        private set
    lateinit var selfImprovement: SelfImprovementEngine
        private set
    lateinit var appLauncher: AppLauncherRepository
        private set
    lateinit var termuxBridge: TermuxBridge
        private set
    lateinit var systemBridge: SystemControlBridge
        private set
    lateinit var workspaceStore: WorkspaceFileStore
        private set
    lateinit var voiceEngine: VoiceEngine
        private set
    lateinit var githubClient: GitHubRepoClient
        private set
    lateinit var mcpClient: McpJsonRpcClient
        private set
    lateinit var episodeRepo: com.rose.os.core.memory.EpisodeRepository
        private set
    lateinit var banditRouter: com.rose.os.core.ai.BanditModelRouter
        private set
    lateinit var releaseUpdateChecker: com.rose.os.core.update.ReleaseUpdateChecker
        private set
    lateinit var otaInstaller: com.rose.os.platform.update.OtaInstaller
        private set
    lateinit var uiWorldGraphRepo: com.rose.os.core.world.UiWorldGraphRepository
        private set
    lateinit var uiWorldGraph: com.rose.os.core.world.UiWorldGraph
        private set
    lateinit var skillRepo: com.rose.os.core.skills.SkillRepository
        private set
    lateinit var skillCompiler: com.rose.os.core.skills.SkillCompiler
        private set
    lateinit var skillReplayEngine: com.rose.os.core.skills.SkillReplayEngine
        private set
    lateinit var evolutionRepo: com.rose.os.core.evolution.EvolutionRepository
        private set
    lateinit var gepaEvolver: com.rose.os.core.evolution.GepaPromptEvolver
        private set
    lateinit var dreamBudgetStore: com.rose.os.core.evolution.DreamBudgetStore
        private set
    lateinit var dreamCycleEngine: com.rose.os.core.evolution.DreamCycleEngine
        private set
    lateinit var githubEvolutionClient: com.rose.os.core.evolution.GitHubEvolutionClient
        private set
    lateinit var evolutionProposalManager: com.rose.os.core.evolution.EvolutionProposalManager
        private set

    val transport = UrlConnectionTransport()

    private val _cachedProviders = MutableStateFlow<List<AiProviderConfig>>(emptyList())
    val cachedProviders: StateFlow<List<AiProviderConfig>> = _cachedProviders.asStateFlow()

    private val _preferredProviderId = MutableStateFlow("")
    val preferredProviderId: StateFlow<String> = _preferredProviderId.asStateFlow()

    private val _pendingPreviewPath = MutableStateFlow<String?>(null)
    val pendingPreviewPath: StateFlow<String?> = _pendingPreviewPath.asStateFlow()

    private val _workspaceRevision = MutableStateFlow(0)
    val workspaceRevision: StateFlow<Int> = _workspaceRevision.asStateFlow()

    private val _isGuestLocked = MutableStateFlow(false)
    val isGuestLocked: StateFlow<Boolean> = _isGuestLocked.asStateFlow()

    @Volatile
    var onWakeCommandReceived: ((CoreAgentId, String) -> Unit)? = null

    @Volatile
    var onWakeReplyListener: ((CoreAgentId, String) -> Unit)? = null

    @Volatile
    var onBackgroundProgressListener: ((String) -> Unit)? = null

    @Volatile
    var onBackgroundStopCommand: (() -> Unit)? = null

    @Volatile
    private var sharedOrchestrator: RoseOrchestrator? = null

    override fun onCreate() {
        super.onCreate()
        eventBus = AgentEventBus()
        messageBus = AgentMessageBus(legacyEventBus = eventBus)
        registry = RoseEcosystemRegistry(eventBus)
        db = RoseDatabaseHelper(this)
        vault = SecureKeyVault(this)
        marketplace = CapabilityMarketplaceStore(seedDefaults = true)
        val persistedExt = runCatching { db.listExtensions() }.getOrDefault(emptyList())
        if (persistedExt.isNotEmpty()) {
            marketplace.replaceAll(persistedExt)
        }
        val persistedSnaps = runCatching { db.listMarketplaceSnapshots() }.getOrDefault(emptyList())
        if (persistedSnaps.isNotEmpty()) {
            marketplace.replaceSnapshots(persistedSnaps)
        }
        selfImprovement = SelfImprovementEngine(runCatching { db.listLessons() }.getOrDefault(emptyList()))
        appLauncher = AppLauncherRepository(this)
        termuxBridge = TermuxBridge(this)
        systemBridge = SystemControlBridge(this)
        workspaceStore = WorkspaceFileStore(this)
        voiceEngine = VoiceEngine(this).apply {
            speakRepliesEnabled = vault.getString("speak_replies", "true") != "false"
        }
        githubClient = GitHubRepoClient(transport)
        mcpClient = McpJsonRpcClient(transport)

        episodeRepo = object : com.rose.os.core.memory.EpisodeRepository {
            override fun recordEpisode(episode: com.rose.os.core.memory.EpisodeRecord) {
                runCatching { db.recordEpisode(episode) }
            }
            override fun listEpisodes(limit: Int, includeGuest: Boolean) =
                runCatching { db.listEpisodes(limit, includeGuest) }.getOrDefault(emptyList())
            override fun deleteGuestEpisodes(): Int =
                runCatching { db.deleteGuestEpisodes() }.getOrDefault(0)
            override fun getReliability(key: String) =
                runCatching { db.getToolReliability(key) }.getOrNull()
            override fun updateReliability(key: String, success: Boolean, latencyMs: Long, tokensEst: Int) {
                runCatching { db.updateToolReliability(key, success, latencyMs, tokensEst) }
            }
            override fun listReliability(limit: Int) =
                runCatching { db.listToolReliability(limit) }.getOrDefault(emptyList())
        }
        banditRouter = com.rose.os.core.ai.BanditModelRouter(episodeRepo)
        releaseUpdateChecker = com.rose.os.core.update.ReleaseUpdateChecker(
            transport = transport,
            optionalTokenProvider = { vault.getSecret("github_evolution_pat") }
        )
        otaInstaller = com.rose.os.platform.update.OtaInstaller(this)
        _isGuestLocked.value = vault.getString(KEY_GUEST_LOCKED, "false") == "true"

        uiWorldGraphRepo = object : com.rose.os.core.world.UiWorldGraphRepository {
            override fun upsertNode(node: com.rose.os.core.world.UiNode) { runCatching { db.upsertUiNode(node) } }
            override fun getNode(nodeHash: String) = runCatching { db.getUiNode(nodeHash) }.getOrNull()
            override fun listNodes(packageName: String?, limit: Int) =
                runCatching { db.listUiNodes(packageName, limit) }.getOrDefault(emptyList())
            override fun upsertEdge(edge: com.rose.os.core.world.UiEdge) { runCatching { db.upsertUiEdge(edge) } }
            override fun getEdge(edgeId: String) = runCatching { db.getUiEdge(edgeId) }.getOrNull()
            override fun listEdges(packageName: String, fromNode: String?, limit: Int) =
                runCatching { db.listUiEdges(packageName, fromNode, limit) }.getOrDefault(emptyList())
            override fun listAllEdges(limit: Int) =
                runCatching { db.listAllUiEdges(limit) }.getOrDefault(emptyList())
            override fun deletePackageGraph(packageName: String): Int =
                runCatching { db.deletePackageGraph(packageName) }.getOrDefault(0)
        }
        uiWorldGraph = com.rose.os.core.world.UiWorldGraph(
            repo = uiWorldGraphRepo,
            appMapProjector = { pkg, labels ->
                runCatching {
                    val appLabel = appLauncher.appLabelForPackage(pkg)
                    db.upsertLearnedApp(pkg, appLabel, labels)
                }
            },
            customBlockedPackagesProvider = { RoseAccessibilityService.customBlockedPackages }
        )
        skillRepo = object : com.rose.os.core.skills.SkillRepository {
            override fun upsertSkill(skill: com.rose.os.core.skills.CompiledSkill) { runCatching { db.upsertCompiledSkill(skill) } }
            override fun getSkill(skillId: String) = runCatching { db.getCompiledSkill(skillId) }.getOrNull()
            override fun listSkills(enabledOnly: Boolean, limit: Int) =
                runCatching { db.listCompiledSkills(enabledOnly, limit) }.getOrDefault(emptyList())
            override fun deleteSkill(skillId: String): Boolean =
                runCatching { db.deleteCompiledSkill(skillId) }.getOrDefault(false)
            override fun updateSkillOutcome(skillId: String, succeeded: Boolean) {
                runCatching { db.updateCompiledSkillOutcome(skillId, succeeded) }
            }
        }
        skillCompiler = com.rose.os.core.skills.SkillCompiler { RoseAccessibilityService.customBlockedPackages }
        val screenDriver = object : com.rose.os.core.skills.SkillScreenDriver {
            override fun isConnected(): Boolean = RoseAccessibilityService.instance != null
            override fun foregroundPackage(): String = RoseAccessibilityService.instance?.foregroundPackage().orEmpty()
            override fun captureState() = RoseAccessibilityService.instance?.captureSnapshot()?.toUiScreenState()
            override fun launchApp(packageName: String): Boolean =
                runCatching {
                    val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    true
                }.getOrDefault(false)
            override fun countMatches(selector: String): Int =
                RoseAccessibilityService.instance?.countMatchesByText(selector) ?: 0
            override fun click(selector: String): Boolean =
                RoseAccessibilityService.instance?.clickByText(selector) ?: false
            override fun typeText(text: String): Boolean =
                RoseAccessibilityService.instance?.typeIntoFocused(text) ?: false
            override fun scroll(forward: Boolean): Boolean =
                if (forward) RoseAccessibilityService.instance?.scrollForward() ?: false
                else RoseAccessibilityService.instance?.scrollBackward() ?: false
            override fun swipe(direction: String): Boolean =
                RoseAccessibilityService.instance?.performSwipe(direction) ?: false
            override fun pressBack(): Boolean =
                RoseAccessibilityService.instance?.performBack() ?: false
            override suspend fun delayMs(ms: Long) { kotlinx.coroutines.delay(ms) }
        }
        skillReplayEngine = com.rose.os.core.skills.SkillReplayEngine(
            driver = screenDriver,
            skillRepo = skillRepo,
            worldGraph = uiWorldGraph,
            customBlockedPackagesProvider = { RoseAccessibilityService.customBlockedPackages }
        )

        modelRegistry = ModelRegistry(
            transport = transport,
            secretResolver = { ref -> vault.getSecret(ref.alias) },
            onRoutingEvent = { ev ->
                appScope.launch(Dispatchers.IO) {
                    runCatching { db.recordModelRoutingLog(ev) }
                }
            }
        ).apply {
            banditRouter = this@RoseApplication.banditRouter
            onAccountRateLimited = { accountId, untilMs ->
                vault.putString("account_429_until_$accountId", untilMs.toString())
            }
            accountCooldownProvider = { accountId ->
                vault.getString("account_429_until_$accountId", "0").toLongOrNull() ?: 0L
            }
        }

        evolutionRepo = object : com.rose.os.core.evolution.EvolutionRepository {
            override fun upsertEvalCase(evalCase: com.rose.os.core.evolution.EvalCase) { runCatching { db.upsertEvalCase(evalCase) } }
            override fun listEvalCases(limit: Int) = runCatching { db.listEvalCases(limit) }.getOrDefault(emptyList())
            override fun upsertEvalRun(run: com.rose.os.core.evolution.EvalRun) { runCatching { db.upsertEvalRun(run) } }
            override fun listEvalRuns(agentId: String?, limit: Int) =
                runCatching { db.listEvalRuns(agentId, limit) }.getOrDefault(emptyList())
            override fun upsertPromptVariant(variant: com.rose.os.core.evolution.PromptVariant) { runCatching { db.upsertPromptVariant(variant) } }
            override fun getPromptVariant(variantId: String) = runCatching { db.getPromptVariant(variantId) }.getOrNull()
            override fun listPromptVariants(agentId: String?, limit: Int) =
                runCatching { db.listPromptVariants(agentId, limit) }.getOrDefault(emptyList())
            override fun upsertDreamInsight(insight: com.rose.os.core.evolution.DreamInsight) { runCatching { db.upsertDreamInsight(insight) } }
            override fun listDreamInsights(limit: Int) = runCatching { db.listDreamInsights(limit) }.getOrDefault(emptyList())
            override fun upsertProposal(proposal: com.rose.os.core.evolution.EvolutionProposal) { runCatching { db.upsertEvolutionProposal(proposal) } }
            override fun getProposal(proposalId: String) = runCatching { db.getEvolutionProposal(proposalId) }.getOrNull()
            override fun listProposals(limit: Int) = runCatching { db.listEvolutionProposals(limit) }.getOrDefault(emptyList())
        }
        dreamBudgetStore = object : com.rose.os.core.evolution.DreamBudgetStore {
            override fun getBudgetDate(): String = vault.getString("dream_budget_date", "")
            override fun getAttemptsToday(): Int = vault.getString("dream_http_attempts_today", "0").toIntOrNull() ?: 0
            override fun saveBudget(dateIso: String, attempts: Int) {
                vault.putString("dream_budget_date", dateIso)
                vault.putString("dream_http_attempts_today", attempts.toString())
            }
        }
        gepaEvolver = com.rose.os.core.evolution.GepaPromptEvolver(
            modelRegistry = modelRegistry,
            evolutionRepo = evolutionRepo,
            onPersistAgentConfig = { cfg -> appScope.launch(Dispatchers.IO) { runCatching { db.upsertAgentModelConfig(cfg) } } },
            autoPromoteEnabled = { vault.getString("auto_promote_tier2", "true") != "false" }
        )
        dreamCycleEngine = com.rose.os.core.evolution.DreamCycleEngine(
            episodeRepo = episodeRepo,
            evolutionRepo = evolutionRepo,
            gepaEvolver = gepaEvolver,
            modelRegistry = modelRegistry,
            budgetStore = dreamBudgetStore,
            skillRepo = skillRepo,
            configProvider = {
                com.rose.os.core.evolution.DreamConfig(
                    dailyHttpAttemptCap = (vault.getString("dream_daily_http_cap", "12").toIntOrNull() ?: 12).coerceIn(2, 40)
                )
            }
        )
        githubEvolutionClient = com.rose.os.core.evolution.GitHubEvolutionClient(transport)
        evolutionProposalManager = com.rose.os.core.evolution.EvolutionProposalManager(
            evolutionRepo = evolutionRepo,
            githubClient = githubEvolutionClient,
            repoSlugProvider = { vault.getString("github_evolution_repo", "aszone8511/ROSE-") },
            patProvider = { vault.getSecret("github_evolution_pat") }
        )

        if (db.listUsers().isEmpty()) {
            db.upsertUser(
                UserProfile(
                    id = "owner-raza",
                    displayName = "Raza",
                    role = AccessLevel.OWNER,
                    communicationStyle = "Sharp, concise, poised partner inspired by JARVIS & FRIDAY"
                )
            )
        }

        _preferredProviderId.value = vault.getString("preferred_provider_id", "")
        modelRegistry.globalDefaultAccountId = _preferredProviderId.value.takeIf { it.isNotBlank() }
        refreshProviderCache()
        loadPersistedModelRoutingState()

        // Privacy-safe Accessibility defaults: passive learning strictly OFF until user opts in
        RoseAccessibilityService.passiveLearningEnabled =
            vault.getString("accessibility_passive_learning", "false") == "true"
        RoseAccessibilityService.customBlockedPackages =
            vault.getString("accessibility_blocked_packages", "")
                .split("\n", ",")
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()

        RoseAccessibilityService.onAppStructureLearned = { pkg, labels ->
            if (!_isGuestLocked.value) {
                appScope.launch(Dispatchers.IO) {
                    runCatching {
                        val appLabel = appLauncher.appLabelForPackage(pkg)
                        db.upsertLearnedApp(pkg, appLabel, labels)
                    }
                }
            }
        }

        RoseAccessibilityService.onRoseTransitionRecorded = { traceStep ->
            if (!_isGuestLocked.value) {
                appScope.launch(Dispatchers.IO) {
                    runCatching { uiWorldGraph.recordTransition(traceStep) }
                }
            }
        }

        com.rose.os.platform.background.RoseMaintenanceJobService.schedule(this)
    }

    private fun loadPersistedModelRoutingState() {
        val savedConfigs = runCatching { db.listAgentModelConfigs() }.getOrDefault(emptyList())
        if (savedConfigs.isNotEmpty()) {
            modelRegistry.replaceAgentConfigs(savedConfigs)
        }
        val savedLogs = runCatching { db.listModelRoutingLogs(100) }.getOrDefault(emptyList())
        if (savedLogs.isNotEmpty()) {
            modelRegistry.replaceRoutingLogs(savedLogs)
        }
    }

    private fun syncProviderAccountsToRegistry(configs: List<AiProviderConfig>) {
        val existingById = runCatching { db.listProviderAccounts() }.getOrDefault(emptyList())
            .associateBy { it.accountId }
        val accounts = configs.map { cfg ->
            val discovered = loadDiscoveredModels(cfg.id)
                .ifEmpty { existingById[cfg.id]?.discoveredModels.orEmpty() }
                .ifEmpty { listOf(cfg.model).filter { it.isNotBlank() } }
            ProviderAccount(
                accountId = cfg.id,
                displayName = cfg.displayName,
                type = cfg.type,
                baseUrl = cfg.baseUrl,
                apiKeyRef = VaultKeyRef("api_key_${cfg.id}"),
                enabled = cfg.enabled,
                isFreeTier = cfg.isFreeTier,
                discoveredModels = discovered,
                lastHealthStatus = if (cfg.apiKey.isNotBlank()) {
                    existingById[cfg.id]?.lastHealthStatus?.takeUnless { it == "UNTESTED" } ?: "KEY_SAVED"
                } else "NO_KEY",
                lastCheckedMs = existingById[cfg.id]?.lastCheckedMs ?: 0L,
                hasApiKey = cfg.apiKey.isNotBlank()
            )
        }
        modelRegistry.replaceAccounts(accounts)
        appScope.launch(Dispatchers.IO) {
            runCatching {
                accounts.forEach { db.upsertProviderAccount(it) }
            }
        }
    }

    fun defaultModelByAccountMap(): Map<String, String> =
        _cachedProviders.value.associate { it.id to it.model }

    fun saveAgentModelConfig(config: AgentModelConfig) {
        modelRegistry.setAgentConfig(config)
        sharedOrchestrator = null
        appScope.launch(Dispatchers.IO) {
            runCatching { db.upsertAgentModelConfig(config) }
        }
    }

    fun resetAgentModelConfig(agentId: String) {
        modelRegistry.resetAgentConfig(agentId)
        sharedOrchestrator = null
        appScope.launch(Dispatchers.IO) {
            runCatching { db.deleteAgentModelConfig(agentId) }
        }
    }

    fun setAccessibilityPassiveLearning(enabled: Boolean) {
        vault.putString("accessibility_passive_learning", if (enabled) "true" else "false")
        RoseAccessibilityService.passiveLearningEnabled = enabled
    }

    fun setAccessibilityBlockedPackages(packages: Set<String>) {
        val clean = packages.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        vault.putString("accessibility_blocked_packages", clean.joinToString("\n"))
        RoseAccessibilityService.customBlockedPackages = clean
    }

    fun setSpeakRepliesEnabled(enabled: Boolean) {
        vault.putString("speak_replies", if (enabled) "true" else "false")
        voiceEngine.speakRepliesEnabled = enabled
        if (!enabled) voiceEngine.stopSpeaking()
    }

    fun restrictedGuestProfile() = UserProfile(
        id = "guest-session",
        displayName = "Guest",
        role = AccessLevel.LIMITED_GUEST,
        grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.LOCK_INFO),
        communicationStyle = "Polite, concise, restricted to non-sensitive chat only"
    )

    fun activeOwnerProfile(): UserProfile =
        runCatching { db.ownerProfile() }.getOrNull()
            ?: runCatching { db.listUsers().firstOrNull() }.getOrNull()
            ?: UserProfile("owner-raza", "Raza", AccessLevel.OWNER)

    fun enterGuestLockSession() {
        _isGuestLocked.value = true
        vault.putString(KEY_GUEST_LOCKED, "true")
        appScope.launch(Dispatchers.IO) {
            db.logSecurityEvent("GUEST_SESSION_LOCKED", "Switched active session to restricted LIMITED_GUEST")
        }
    }

    fun unlockOwnerSession() {
        _isGuestLocked.value = false
        vault.putString(KEY_GUEST_LOCKED, "false")
        appScope.launch(Dispatchers.IO) {
            runCatching { db.deleteGuestChatMessages() }
            runCatching { db.deleteGuestEpisodes() }
        }
    }

    fun requestPreview(path: String) {
        _workspaceRevision.value += 1
        _pendingPreviewPath.value = path
    }

    fun consumePreviewRequest() {
        _pendingPreviewPath.value = null
    }

    fun notifyWorkspaceChanged() {
        _workspaceRevision.value += 1
    }

    fun dispatchWakeCommand(core: CoreAgentId, command: String) {
        val uiListener = onWakeCommandReceived
        if (uiListener != null) {
            uiListener(core, command)
            return
        }
        val isGuest = _isGuestLocked.value
        val user = if (isGuest) restrictedGuestProfile() else activeOwnerProfile()
        appScope.launch(Dispatchers.IO) {
            db.saveChatMessage(
                fromUser = true,
                agentName = "ROSE",
                title = user.displayName.uppercase(),
                body = command,
                badge = "VOICE",
                planSteps = emptyList(),
                isGuest = isGuest,
                sessionOwnerId = user.id
            )
            val res = orchestrator().handleMessage(
                prompt = command,
                speaker = user,
                preferredCore = core,
                onProgress = { step ->
                    onBackgroundProgressListener?.invoke(step.label)
                }
            )
            if (res.savedFiles.isNotEmpty()) {
                notifyWorkspaceChanged()
            }
            val cleanReply = RoseResponseComposer.composeUserReply(res.replyText)
            val badge = if (res.fallbackUsed) "FALLBACK" else if (res.ultronAudit.approved) "VERIFIED" else "CHECK"
            db.saveChatMessage(
                fromUser = false,
                agentName = "ROSE",
                title = "ROSE",
                body = cleanReply,
                badge = badge,
                planSteps = res.planSteps,
                savedFiles = res.savedFiles,
                previewHtmlPath = res.previewHtmlPath,
                isGuest = isGuest,
                sessionOwnerId = user.id
            )
            if (vault.getString("speak_replies", "true") != "false") {
                voiceEngine.speak(cleanReply)
            }
            onWakeReplyListener?.invoke(CoreAgentId.ROSE, cleanReply)
        }
    }

    fun proactiveSuggestions(ownerName: String, batteryPercent: Int, freeStorageGb: Double): List<ProactiveSuggestion> {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val ctx = ProactiveContext(
            hourOfDay = hour,
            ownerName = ownerName,
            batteryPercent = batteryPercent,
            freeStorageGb = freeStorageGb,
            readyAiProviders = readyProviderCount(),
            unreadNotificationCount = RoseNotificationListenerService.notifications.value.size,
            learnedAppsCount = runCatching { db.listLearnedApps().size }.getOrDefault(0),
            topMemoryHint = runCatching { db.listMemories(1).firstOrNull()?.content }.getOrNull()
        )
        return ProactiveBriefEngine.buildSuggestions(ctx)
    }

    fun setPreferredProvider(providerId: String) {
        _preferredProviderId.value = providerId
        modelRegistry.globalDefaultAccountId = providerId.takeIf { it.isNotBlank() }
        vault.putString("preferred_provider_id", providerId)
        sharedOrchestrator = null
    }

    fun saveProviderConfig(providerId: String, apiKey: String, model: String, baseUrl: String) {
        val cleanKey = AiSanitizer.cleanApiKey(apiKey)
        val cleanModel = AiSanitizer.cleanModelId(model)
        val cleanUrl = AiSanitizer.cleanBaseUrl(baseUrl)
        vault.putSecret("api_key_$providerId", cleanKey)
        vault.putString("model_$providerId", cleanModel)
        vault.putString("url_$providerId", cleanUrl)
        refreshProviderCache()
    }

    fun saveDiscoveredModels(providerId: String, models: List<String>) {
        vault.putString("models_cache_$providerId", models.joinToString("\n"))
        refreshProviderCache()
    }

    fun loadDiscoveredModels(providerId: String): List<String> =
        vault.getString("models_cache_$providerId", "").split("\n").filter { it.isNotBlank() }

    fun refreshProviderCache() {
        val legacyRetired = setOf(
            "meta-llama/llama-3.3-70b-instruct:free",
            "llama-3.3-70b-versatile",
            "gemini-2.0-flash"
        )
        val loaded = FreeProviderPresets.defaults().map { preset ->
            val savedKey = AiSanitizer.cleanApiKey(vault.getSecret("api_key_${preset.id}"))
            val savedModelRaw = AiSanitizer.cleanModelId(vault.getString("model_${preset.id}", preset.model))
            val effectiveModel = if (savedModelRaw.isBlank() || savedModelRaw in legacyRetired) preset.model else savedModelRaw
            val savedBaseUrl = AiSanitizer.cleanBaseUrl(vault.getString("url_${preset.id}", preset.baseUrl))
                .ifBlank { preset.baseUrl }
            preset.copy(apiKey = savedKey, model = effectiveModel, baseUrl = savedBaseUrl)
        }
        _cachedProviders.value = loaded
        syncProviderAccountsToRegistry(loaded)
        sharedOrchestrator = null
    }

    fun activeCloudProvider(): AiProviderConfig? {
        val all = _cachedProviders.value.filter { it.apiKey.isNotBlank() }
        return all.firstOrNull { it.id == _preferredProviderId.value } ?: all.minByOrNull { it.priority }
    }

    fun currentProviderConfigs(): List<AiProviderConfig> = _cachedProviders.value

    fun readyProviderCount(): Int = _cachedProviders.value.count { it.apiKey.isNotBlank() }

    fun persistMarketplace() {
        runCatching { db.saveExtensions(marketplace.listAll()) }
    }

    fun persistMarketplaceSnapshots() {
        runCatching { db.saveMarketplaceSnapshots(marketplace.snapshots()) }
    }

    fun aiRouter(): AiRouter = AiRouter(
        configs = _cachedProviders.value,
        transport = transport,
        preferredProviderId = _preferredProviderId.value.takeIf { it.isNotBlank() }
    )

    private fun buildEvidenceVerifier(): IndependentEvidenceVerifier = object : IndependentEvidenceVerifier {
        override fun verifyFileExists(relativePath: String): VerificationEvidence? =
            if (workspaceStore.exists(relativePath)) {
                VerificationEvidence("disk_verified_exists", relativePath)
            } else null

        override fun verifyFileMoved(sourcePath: String, destPath: String): List<VerificationEvidence> {
            val out = mutableListOf<VerificationEvidence>()
            if (workspaceStore.exists(destPath)) out.add(VerificationEvidence("disk_dest_exists", destPath))
            if (!workspaceStore.exists(sourcePath)) out.add(VerificationEvidence("disk_source_removed", sourcePath))
            return out
        }

        override fun verifyAppForeground(expectedQuery: String): VerificationEvidence? {
            val fg = RoseAccessibilityService.instance?.foregroundPackage().orEmpty()
            return if (fg.isNotBlank() && fg.contains(expectedQuery.trim().lowercase().replace(" ", ""), true)) {
                VerificationEvidence("foreground_verified", fg)
            } else if (fg.isNotBlank()) {
                VerificationEvidence("foreground_pkg", fg)
            } else null
        }

        override fun verifySettingValue(settingName: String, expectedValue: String): VerificationEvidence? {
            return when {
                settingName.contains("bright", true) -> {
                    val actual = systemBridge.getBrightnessPercent()
                    if (actual >= 0) VerificationEvidence("brightness_readback", "$actual%") else null
                }
                else -> {
                    val actual = systemBridge.getVolumePercent(settingName)
                    if (actual >= 0) VerificationEvidence("volume_readback", "$actual%") else null
                }
            }
        }
    }

    fun orchestrator(): RoseOrchestrator {
        sharedOrchestrator?.let { return it }
        val router = aiRouter()
        val executor = AndroidToolExecutor(
            appLauncher = appLauncher,
            termuxBridge = termuxBridge,
            marketplace = marketplace,
            db = db,
            systemBridge = systemBridge,
            workspaceStore = workspaceStore,
            githubClient = githubClient,
            onPersistMarketplace = { persistMarketplace() },
            onOpenPreview = { requestPreview(it) },
            configuredAiCount = { readyProviderCount() },
            ownerName = { activeOwnerProfile().displayName },
            mcpClient = mcpClient,
            transport = transport,
            visionAnalyzer = { prompt, b64 ->
                val res = modelRegistry.analyzeImageForVisionAgent(
                    prompt = prompt,
                    base64Jpeg = b64,
                    defaultModelByAccount = defaultModelByAccountMap()
                )
                if (res.success) Result.success(res.text) else Result.failure(IllegalStateException(res.text))
            }
        )
        val contextProvider = object : ContextMemoryProvider {
            override fun topMemories(limit: Int): List<String> =
                runCatching { db.listMemories(limit).map { it.content } }.getOrDefault(emptyList())

            override fun learnedAppSummaries(limit: Int): List<String> =
                runCatching {
                    db.listLearnedApps().take(limit).map { "${it.appLabel}: ${it.knownElements.take(6).joinToString(", ")}" }
                }.getOrDefault(emptyList())

            override fun activeSkillSummaries(limit: Int): List<String> =
                marketplace.listAll()
                    .filter {
                        it.kind == ExtensionKind.SKILL &&
                            (it.status == ExtensionStatus.ACTIVE || it.status == ExtensionStatus.TESTED || it.status == ExtensionStatus.PREPARED)
                    }
                    .take(limit)
                    .map { "${it.name}: ${it.description}" }
        }
        return RoseOrchestrator(
            registry = registry,
            aiRouter = router,
            toolExecutor = executor,
            selfImprovement = selfImprovement,
            contextMemoryProvider = contextProvider,
            modelRegistry = modelRegistry,
            messageBus = messageBus,
            evidenceVerifier = buildEvidenceVerifier(),
            defaultModelsProvider = { defaultModelByAccountMap() },
            episodeRepo = episodeRepo,
            cognitiveRouter = com.rose.os.core.orchestrator.CognitiveRouter(
                skillRepo = skillRepo,
                episodeRepo = episodeRepo
            ),
            skillReplayEngine = skillReplayEngine,
            isGuestLockedProvider = { _isGuestLocked.value },
            activePromptVariantProvider = { taskClassId ->
                evolutionRepo.listPromptVariants(taskClassId, limit = 10)
                    .firstOrNull { it.status == com.rose.os.core.evolution.VariantStatus.PROMOTED }
                    ?.variantId
            }
        ).also { sharedOrchestrator = it }
    }

    override fun onTerminate() {
        voiceEngine.release()
        super.onTerminate()
    }

    companion object {
        const val KEY_GUEST_LOCKED = "is_guest_locked"
    }
}
