package com.rose.os

import android.app.Application
import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.FreeProviderPresets
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.ai.UrlConnectionTransport
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.orchestrator.RoseOrchestrator
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import com.rose.os.platform.AndroidToolExecutor
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.storage.RoseDatabaseHelper
import com.rose.os.platform.storage.SecureKeyVault
import com.rose.os.platform.system.SystemControlBridge
import com.rose.os.platform.termux.TermuxBridge
import com.rose.os.platform.voice.VoiceEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class RoseApplication : Application() {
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
    lateinit var voiceEngine: VoiceEngine
        private set
    lateinit var githubClient: GitHubRepoClient
        private set
    lateinit var mcpClient: McpJsonRpcClient
        private set

    val transport = UrlConnectionTransport()

    private val _cachedProviders = MutableStateFlow<List<AiProviderConfig>>(emptyList())
    val cachedProviders: StateFlow<List<AiProviderConfig>> = _cachedProviders.asStateFlow()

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
        selfImprovement = SelfImprovementEngine(runCatching { db.listLessons() }.getOrDefault(emptyList()))
        appLauncher = AppLauncherRepository(this)
        termuxBridge = TermuxBridge(this)
        systemBridge = SystemControlBridge(this)
        voiceEngine = VoiceEngine(this)
        githubClient = GitHubRepoClient(transport)
        mcpClient = McpJsonRpcClient(transport)

        if (db.listUsers().isEmpty()) {
            db.upsertUser(
                UserProfile(
                    id = "owner-raza",
                    displayName = "Raza",
                    role = AccessLevel.OWNER,
                    communicationStyle = "Calm, sharp, futuristic partner inspired by JARVIS & FRIDAY"
                )
            )
        }

        refreshProviderCache()

        RoseAccessibilityService.onAppStructureLearned = { pkg, labels ->
            val appLabel = appLauncher.appLabelForPackage(pkg)
            db.upsertLearnedApp(pkg, appLabel, labels)
        }
    }

    fun refreshProviderCache() {
        val loaded = FreeProviderPresets.defaults().map { preset ->
            val savedKey = vault.getSecret("api_key_${preset.id}")
            val savedModel = vault.getString("model_${preset.id}", preset.model)
            val savedBaseUrl = vault.getString("url_${preset.id}", preset.baseUrl)
            preset.copy(apiKey = savedKey, model = savedModel, baseUrl = savedBaseUrl)
        }
        _cachedProviders.value = loaded
        // Rebuild orchestrator only when keys/models actually change
        sharedOrchestrator = null
    }

    fun currentProviderConfigs(): List<AiProviderConfig> = _cachedProviders.value

    fun readyProviderCount(): Int = _cachedProviders.value.count {
        it.apiKey.isNotBlank()
    }

    fun persistMarketplace() {
        runCatching { db.saveExtensions(marketplace.listAll()) }
    }

    fun orchestrator(): RoseOrchestrator {
        sharedOrchestrator?.let { return it }
        val router = AiRouter(_cachedProviders.value, transport)
        val executor = AndroidToolExecutor(
            appLauncher = appLauncher,
            termuxBridge = termuxBridge,
            marketplace = marketplace,
            db = db,
            systemBridge = systemBridge,
            configuredAiCount = { readyProviderCount() }
        )
        return RoseOrchestrator(
            registry = registry,
            aiRouter = router,
            toolExecutor = executor,
            selfImprovement = selfImprovement
        ).also { sharedOrchestrator = it }
    }

    override fun onTerminate() {
        voiceEngine.release()
        super.onTerminate()
    }
}
