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

    private val transport = UrlConnectionTransport()

    override fun onCreate() {
        super.onCreate()
        eventBus = AgentEventBus()
        registry = RoseEcosystemRegistry(eventBus)
        db = RoseDatabaseHelper(this)
        vault = SecureKeyVault(this)
        marketplace = CapabilityMarketplaceStore(seedDefaults = true)
        selfImprovement = SelfImprovementEngine(db.listLessons())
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
                    communicationStyle = "Calm, sharp, supportive partner inspired by JARVIS & FRIDAY"
                )
            )
        }

        RoseAccessibilityService.onAppStructureLearned = { pkg, labels ->
            val appLabel = appLauncher.appLabelForPackage(pkg)
            db.upsertLearnedApp(pkg, appLabel, labels)
        }
    }

    fun currentProviderConfigs(): List<AiProviderConfig> {
        return FreeProviderPresets.defaults().map { preset ->
            val savedKey = vault.getSecret("api_key_${preset.id}")
            val savedModel = vault.getString("model_${preset.id}", preset.model)
            val savedBaseUrl = vault.getString("url_${preset.id}", preset.baseUrl)
            preset.copy(apiKey = savedKey, model = savedModel, baseUrl = savedBaseUrl)
        }
    }

    fun buildOrchestrator(): RoseOrchestrator {
        val router = AiRouter(currentProviderConfigs(), transport)
        val executor = AndroidToolExecutor(appLauncher, termuxBridge, marketplace)
        return RoseOrchestrator(
            registry = registry,
            aiRouter = router,
            toolExecutor = executor,
            selfImprovement = selfImprovement
        )
    }

    override fun onTerminate() {
        voiceEngine.release()
        super.onTerminate()
    }
}
