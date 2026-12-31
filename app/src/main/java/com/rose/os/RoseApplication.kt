package com.rose.os

import android.app.Application
import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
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

    private val _preferredProviderId = MutableStateFlow("")
    val preferredProviderId: StateFlow<String> = _preferredProviderId.asStateFlow()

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
                    communicationStyle = "Sharp, cinematic, poised partner inspired by JARVIS & FRIDAY"
                )
            )
        }

        _preferredProviderId.value = vault.getString("preferred_provider_id", "")
        refreshProviderCache()

        RoseAccessibilityService.onAppStructureLearned = { pkg, labels ->
            val appLabel = appLauncher.appLabelForPackage(pkg)
            db.upsertLearnedApp(pkg, appLabel, labels)
        }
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
            // Auto-migrate retired v1/v2 model IDs to live Dec 2026 defaults!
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

    fun orchestrator(): RoseOrchestrator {
        sharedOrchestrator?.let { return it }
        val router = AiRouter(
            configs = _cachedProviders.value,
            transport = transport,
            preferredProviderId = _preferredProviderId.value.takeIf { it.isNotBlank() }
        )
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
