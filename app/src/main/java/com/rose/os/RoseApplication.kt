package com.rose.os

import android.app.Application
import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.ai.UrlConnectionTransport
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.orchestrator.ContextMemoryProvider
import com.rose.os.core.orchestrator.RoseOrchestrator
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
    lateinit var registry: RoseEcosystemRegistry
        private set
    lateinit var db: RoseDatabaseHelper
        private set
    lateinit var vault: SecureKeyVault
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
    var onBackgroundStopCommand: (() -> Unit)? = null

    @Volatile
    private var sharedOrchestrator: RoseOrchestrator? = null

    override fun onCreate() {
        super.onCreate()
        eventBus = AgentEventBus()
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
        voiceEngine = VoiceEngine(this)
        githubClient = GitHubRepoClient(transport)
        mcpClient = McpJsonRpcClient(transport)

        if (db.listUsers().isEmpty()) {
            db.upsertUser(
                UserProfile(
                    id = "owner-raza",
                    displayName = "Raza",
                    role = AccessLevel.OWNER,
                    communicationStyle = "Sharp, cinematic, poised partner inspired by JARVIS & FRIDAY"
                )
            )
        }

        _preferredProviderId.value = vault.getString("preferred_provider_id", "")
        refreshProviderCache()

        RoseAccessibilityService.onAppStructureLearned = { pkg, labels ->
            appScope.launch(Dispatchers.IO) {
                runCatching {
                    val appLabel = appLauncher.appLabelForPackage(pkg)
                    db.upsertLearnedApp(pkg, appLabel, labels)
                }
            }
        }
    }

    fun restrictedGuestProfile() = UserProfile(
        id = "guest-session",
        displayName = "Guest",
        role = AccessLevel.LIMITED_GUEST,
        grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.LOCK_INFO),
        communicationStyle = "Polite, concise, restricted to non-sensitive chat only"
    )

    fun enterGuestLockSession() {
        _isGuestLocked.value = true
        appScope.launch(Dispatchers.IO) {
            db.logSecurityEvent("GUEST_SESSION_LOCKED", "Switched active session to restricted LIMITED_GUEST")
        }
    }

    fun unlockOwnerSession() {
        _isGuestLocked.value = false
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
        // Fallback when UI Activity is not in foreground: run directly in appScope, save to DB, speak & notify!
        val user = if (_isGuestLocked.value) {
            restrictedGuestProfile()
        } else {
            runCatching { db.listUsers().firstOrNull() }.getOrNull()
                ?: UserProfile("owner-raza", "Raza", AccessLevel.OWNER)
        }
        appScope.launch(Dispatchers.IO) {
            db.saveChatMessage(true, core.name, user.displayName.uppercase(), command, "WAKE", emptyList())
            val res = orchestrator().handleMessage(command, user, preferredCore = core)
            if (res.savedFiles.isNotEmpty()) {
                notifyWorkspaceChanged()
            }
            val title = "${res.routedTo.name} · ${res.department.shortName.uppercase()}"
            val badge = if (res.ultronAudit.approved) "ULTRON OK" else "CHECK"
            db.saveChatMessage(
                fromUser = false,
                agentName = res.routedTo.name,
                title = title,
                body = res.replyText,
                badge = badge,
                planSteps = res.planSteps,
                savedFiles = res.savedFiles,
                previewHtmlPath = res.previewHtmlPath
            )
            voiceEngine.speak(res.replyText)
            onWakeReplyListener?.invoke(res.routedTo, res.replyText)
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
            ownerName = { runCatching { db.listUsers().firstOrNull()?.displayName }.getOrNull() ?: "Raza" }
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
            contextMemoryProvider = contextProvider
        ).also { sharedOrchestrator = it }
    }

    override fun onTerminate() {
        voiceEngine.release()
        super.onTerminate()
    }
}
