package com.rose.os

import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.VaultKeyRef
import com.rose.os.core.memory.InMemoryEpisodeRepository
import com.rose.os.core.memory.RouteMode
import com.rose.os.core.orchestrator.CognitiveDepth
import com.rose.os.core.orchestrator.CognitiveRouter
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.GlobalBeliefState
import com.rose.os.core.orchestrator.IndependentEvidenceVerifier
import com.rose.os.core.orchestrator.MultiAgentPlanExecutor
import com.rose.os.core.orchestrator.NodeStatus
import com.rose.os.core.orchestrator.ProcessRewardVerifier
import com.rose.os.core.orchestrator.RoseOrchestrator
import com.rose.os.core.orchestrator.SemanticTaskProgram
import com.rose.os.core.orchestrator.TaskNode
import com.rose.os.core.orchestrator.TaskPlan
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import com.rose.os.core.orchestrator.VerifierKind
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import com.rose.os.core.skills.CompiledSkill
import com.rose.os.core.skills.InMemorySkillRepository
import com.rose.os.core.skills.SkillStep
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class Phase10CTest {

    @Test
    fun cognitiveRouter_respectsFastPathSkillPreferredCoreAndComplexity() {
        val eco = RoseEcosystemRegistry()
        val skillRepo = InMemorySkillRepository().apply {
            upsertSkill(
                CompiledSkill(
                    skillId = "sk1",
                    name = "Open YouTube Search",
                    intentPattern = "find video {query}",
                    packageName = "com.google.android.youtube",
                    steps = listOf(SkillStep(0, "CLICK", "Search")),
                    successCount = 5
                )
            )
        }
        val router = CognitiveRouter(skillRepo = skillRepo)
        val orchestrator = RoseOrchestrator(
            registry = eco,
            aiRouter = AiRouter(emptyList()),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "done")
            }
        )

        // 1. Explicit regex fast-path wins
        val fast = router.route("open youtube", orchestrator.classifyIntent("open youtube"))
        assertEquals(CognitiveDepth.SYS1_TOOL, fast.depth)
        assertEquals(RouteMode.SYS1_TOOL, fast.routeMode)

        // 2. Compiled skill hit when no explicit regex tool matches
        val skillHit = router.route("find video lo-fi beats", orchestrator.classifyIntent("find video lo-fi beats"))
        assertEquals(CognitiveDepth.SYS1_SKILL, skillHit.depth)
        assertEquals("lo-fi beats", skillHit.skillMatch?.slotBindings?.get("query"))

        // 3. Guest mode never hits compiled skills
        val guestRoute = router.route("find video lo-fi beats", orchestrator.classifyIntent("find video lo-fi beats"), isGuestLocked = true)
        assertEquals(CognitiveDepth.SYS2_SIMPLE, guestRoute.depth)

        // 4. High complexity with verification triggers CRITIQUE_REVISE
        val deepPrompt = "research the best free android libraries and compare them then save a document and verify the folder"
        val deep = router.route(deepPrompt, orchestrator.classifyIntent(deepPrompt))
        assertEquals(CognitiveDepth.SYS2_CRITIQUE_REVISE, deep.depth)

        // 5. preferredCore = FRIDAY keeps focused call simple
        val friday = router.route(deepPrompt, orchestrator.classifyIntent(deepPrompt), preferredCore = CoreAgentId.FRIDAY)
        assertEquals(CognitiveDepth.SYS2_SIMPLE, friday.depth)
    }

    @Test
    fun semanticTaskProgram_andBeliefState_handleConditionsContradictionsAndLoopCap() {
        val stp = SemanticTaskProgram("demo", maxLoopIterations = 3)
        stp.setString("status", "ready")
        assertTrue(stp.evaluateCondition("status == ready"))
        assertFalse(stp.evaluateCondition("status == blocked"))
        assertTrue(stp.evaluateCondition("!empty:status"))
        assertFalse(stp.evaluateCondition("empty:status"))

        assertTrue(stp.tryNextIteration("retry"))
        assertTrue(stp.tryNextIteration("retry"))
        assertTrue(stp.tryNextIteration("retry"))
        assertFalse(stp.tryNextIteration("retry"))

        val belief = GlobalBeliefState()
        assertFalse(belief.observeAndCheckContradiction("foreground_app", "com.chrome", "tool"))
        assertTrue(belief.observeAndCheckContradiction("foreground_app", "com.youtube", "verifier"))
        assertEquals("com.youtube", belief.get("foreground_app")?.value)
    }

    @Test
    fun processRewardVerifier_rejectsClaimedSuccessWithoutDiskEvidence() {
        val verifier = ProcessRewardVerifier(
            evidenceVerifier = object : IndependentEvidenceVerifier {
                override fun verifyFileExists(relativePath: String): VerificationEvidence? = null
            }
        )
        val node = TaskNode("n1", "Write doc", "memory_docs", "file_write", mapOf("path" to "report.md"), verifierKind = VerifierKind.FILE_EXISTS)
        val fakeOutcome = ExecutionOutcome("file_write", claimedSuccess = true, evidence = listOf(VerificationEvidence("note", "claimed")), outputSummary = "Done")
        val res = verifier.verifyOutcome(node, mapOf("path" to "report.md"), fakeOutcome)
        assertFalse(res.approved)
        assertTrue(res.failedCriteria.any { it.id == "c_file" })
    }

    @Test
    fun multiAgentPlanExecutor_serializesUiLane_parallelizesDisjoint_skipsConditional_andReplans() = runBlocking {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String) =
                HttpResponse(
                    200,
                    """{"model":"llama-real","usage":{"prompt_tokens":10,"completion_tokens":15,"total_tokens":25},"choices":[{"message":{"content":"ok"}}]}"""
                )
        }
        val reg = ModelRegistry(transport = transport, secretResolver = { "gsk_test1234567890" })
        reg.replaceAccounts(listOf(ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k"), discoveredModels = listOf("m1"))))
        val bus = AgentMessageBus()
        val eco = RoseEcosystemRegistry()

        val uiActive = AtomicInteger(0)
        val maxUiActive = AtomicInteger(0)
        val netActive = AtomicInteger(0)
        val maxNetActive = AtomicInteger(0)
        val openAttempts = AtomicInteger(0)

        val toolExec = object : ToolExecutor {
            override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                return when (toolName) {
                    "open_app" -> {
                        val a = openAttempts.incrementAndGet()
                        val cur = uiActive.incrementAndGet()
                        maxUiActive.updateAndGet { maxOf(it, cur) }
                        delay(40)
                        uiActive.decrementAndGet()
                        if (a == 1 && arguments["app_query"] == "The YouTube") {
                            ExecutionOutcome(toolName, false, emptyList(), "not found", "APP_NOT_FOUND")
                        } else {
                            ExecutionOutcome(toolName, true, listOf(VerificationEvidence("launched", "yt")), "Opened")
                        }
                    }
                    "tap_element" -> {
                        val cur = uiActive.incrementAndGet()
                        maxUiActive.updateAndGet { maxOf(it, cur) }
                        delay(40)
                        uiActive.decrementAndGet()
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clicked", "ok")), "Tapped")
                    }
                    "github_search" -> {
                        val cur = netActive.incrementAndGet()
                        maxNetActive.updateAndGet { maxOf(it, cur) }
                        delay(50)
                        netActive.decrementAndGet()
                        ExecutionOutcome(toolName, true, listOf(VerificationEvidence("hits", "2")), "https://github.com/a/b ★100")
                    }
                    else -> ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "done")
                }
            }
        }

        val plan = TaskPlan(
            taskId = "t-lanes",
            goal = "Parallel + lane mutex + repair + condition",
            nodes = listOf(
                TaskNode("u1", "Open app", "automation", "open_app", mapOf("app_query" to "The YouTube")),
                TaskNode("u2", "Tap btn", "automation", "tap_element", mapOf("target" to "Search")),
                TaskNode("r1", "Search 1", "researcher", "github_search", mapOf("query" to "rose"), verifierKind = VerifierKind.SOURCES_PRESENT),
                TaskNode("r2", "Search 2", "researcher", "github_search", mapOf("query" to "android"), verifierKind = VerifierKind.SOURCES_PRESENT),
                TaskNode("c1", "Conditional skip", "verifier", instruction = "Should skip", dependsOn = listOf("r1"), conditionExpr = "missing_var == yes"),
                TaskNode("llm1", "Summarize", "researcher", instruction = "Summarize findings", dependsOn = listOf("r1", "r2"))
            )
        )

        val exec = MultiAgentPlanExecutor(reg, bus, eco, toolExec)
        val res = exec.execute(plan, defaultModels = mapOf("groq" to "m1"))
        assertTrue(res.success)
        assertEquals(1, maxUiActive.get()) // SCREEN_UI serialized!
        assertTrue(maxNetActive.get() >= 1) // Network/read runs freely
        assertEquals(2, openAttempts.get()) // Targeted repair trimmed "The YouTube" -> "youtube"!
        assertEquals(NodeStatus.SKIPPED, res.plan.nodes.first { it.nodeId == "c1" }.status)
        assertEquals(25, res.totalTokens)
        assertTrue(res.routingEvents.isNotEmpty())
    }

    @Test
    fun orchestrator_logsOwnerEpisodesAndExcludesGuestFromReliability() = runBlocking {
        val eco = RoseEcosystemRegistry()
        val epRepo = InMemoryEpisodeRepository()
        val orchestrator = RoseOrchestrator(
            registry = eco,
            aiRouter = AiRouter(emptyList()),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("time", "12:00")), "It is 12:00.")
            },
            episodeRepo = epRepo,
            isGuestLockedProvider = { false }
        )

        val owner = UserProfile("owner", "Raza", AccessLevel.OWNER)
        val guest = UserProfile("g1", "Guest", AccessLevel.LIMITED_GUEST, setOf(RoseCapability.CHAT))

        orchestrator.handleMessage("what time is it", owner)
        orchestrator.handleMessage("what time is it", guest)

        assertEquals(1, epRepo.listEpisodes(includeGuest = false).size)
        assertEquals(2, epRepo.listEpisodes(includeGuest = true).size)
        assertEquals(1, epRepo.getReliability("route:fast_tool")?.sampleCount)
        assertEquals(1, epRepo.deleteGuestEpisodes())
    }
}
