package com.rose.os

import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.VaultKeyRef
import com.rose.os.core.evolution.DreamConfig
import com.rose.os.core.evolution.DreamCycleEngine
import com.rose.os.core.evolution.DryRunSandboxEvalSuite
import com.rose.os.core.evolution.EvalRun
import com.rose.os.core.evolution.EvalTier
import com.rose.os.core.evolution.EvolutionAllowlist
import com.rose.os.core.evolution.GepaPromptEvolver
import com.rose.os.core.evolution.InMemoryDreamBudgetStore
import com.rose.os.core.evolution.InMemoryEvolutionRepository
import com.rose.os.core.evolution.JudgeMode
import com.rose.os.core.evolution.ParetoFrontier
import com.rose.os.core.evolution.VariantStatus
import com.rose.os.core.memory.EpisodeRecord
import com.rose.os.core.memory.ErrorClass
import com.rose.os.core.memory.InMemoryEpisodeRepository
import com.rose.os.core.memory.RouteMode
import com.rose.os.core.memory.TaskClass
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class Phase10DTest {

    @Test
    fun evolutionAllowlist_enforcesNarrowPathsAndBlocksExistingTestsAndSecurity() {
        assertTrue(EvolutionAllowlist.isFileAllowed("app/src/main/java/com/rose/os/core/prompts/Helper.kt", "modified").allowed)
        assertTrue(EvolutionAllowlist.isFileAllowed("app/src/main/java/com/rose/os/core/orchestrator/skills/MySkill.kt", "added").allowed)
        assertTrue(EvolutionAllowlist.isFileAllowed("app/src/test/java/com/rose/os/evolution/MyEvoTest.kt", "added").allowed)

        // Modifying/deleting existing tests or Gradle/Manifest/Security MUST fail
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/test/java/com/rose/os/evolution/MyEvoTest.kt", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/test/java/com/rose/os/Phase10ATest.kt", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/build.gradle.kts", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/main/AndroidManifest.xml", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed(".github/workflows/build-apk.yml", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/main/java/com/rose/os/core/security/UserSecurity.kt", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/main/java/com/rose/os/core/prompts/../security/Hack.kt", "modified").allowed)
        assertFalse(EvolutionAllowlist.isFileAllowed("app/src/main/java/com/rose/os/core/prompts/Removed.kt", "removed").allowed)

        // Batch caps
        assertFalse(
            EvolutionAllowlist.validateBatch(
                listOf(
                    Triple("app/src/main/java/com/rose/os/core/prompts/A.kt", "added", 100),
                    Triple("app/src/main/java/com/rose/os/core/prompts/B.kt", "added", 100),
                    Triple("app/src/main/java/com/rose/os/core/prompts/C.kt", "added", 100),
                    Triple("app/src/main/java/com/rose/os/core/prompts/D.kt", "added", 100)
                )
            ).allowed
        )
        assertFalse(
            EvolutionAllowlist.validateBatch(
                listOf(Triple("app/src/main/java/com/rose/os/core/prompts/Big.kt", "added", 30_000))
            ).allowed
        )
    }

    @Test
    fun deterministicSuite_passes100PercentWithZeroLlmCalls() {
        val run = DryRunSandboxEvalSuite.runDeterministicSuite("v_base", "automation", 120)
        assertEquals(EvalTier.DETERMINISTIC, run.evalTier)
        assertEquals(JudgeMode.DETERMINISTIC, run.judgeMode)
        assertEquals(0.0, run.avgTokens, 0.001)
        assertEquals(1.0, run.passRate, 0.001)
    }

    @Test
    fun paretoFrontier_penalizesPromptBloatAndSelectsNonDominated() {
        val base = EvalRun("r1", "v1", "coder", EvalTier.LIVE_MICRO, 0.80, 300.0, 900.0, 400, JudgeMode.CROSS_MODEL)
        val bloated = EvalRun("r2", "v2", "coder", EvalTier.LIVE_MICRO, 0.80, 350.0, 950.0, 900, JudgeMode.CROSS_MODEL)
        val tighter = EvalRun("r3", "v3", "coder", EvalTier.LIVE_MICRO, 0.80, 250.0, 800.0, 320, JudgeMode.CROSS_MODEL)
        assertTrue(ParetoFrontier.dominates(tighter, base))
        assertTrue(ParetoFrontier.dominates(base, bloated))
        assertFalse(ParetoFrontier.strictlyBetterForAutoPromote(bloated, base))
        assertTrue(ParetoFrontier.strictlyBetterForAutoPromote(tighter, base))
        assertEquals(listOf("r3"), ParetoFrontier.selectFrontier(listOf(base, bloated, tighter)).map { it.runId })
    }

    @Test
    fun dreamCycle_respectsGuestPowerBudgetCapAndAutoRollsBackRegression() = runBlocking {
        val epRepo = InMemoryEpisodeRepository()
        val evoRepo = InMemoryEvolutionRepository()
        val budgetStore = InMemoryDreamBudgetStore()
        val httpCalls = AtomicInteger(0)

        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): HttpResponse {
                httpCalls.incrementAndGet()
                return if (jsonBody.contains("Current instructions:")) {
                    HttpResponse(200, """{"model":"provider-a/m1","usage":{"total_tokens":30},"choices":[{"message":{"content":"Be concise and honest. Return valid JSON when asked and never claim unexecuted phone actions."}}]}""")
                } else {
                    HttpResponse(200, """{"model":"provider-a/m1","usage":{"total_tokens":20},"choices":[{"message":{"content":"{\"steps\":[{\"id\":\"n1\",\"title\":\"Check\",\"agent\":\"automation\",\"tool\":\"device_status\",\"args\":{},\"depends_on\":[]}]}"}}]}""")
                }
            }
        }
        val reg = ModelRegistry(transport = transport, secretResolver = { "gsk_test1234567890" })
        reg.replaceAccounts(listOf(ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k"), discoveredModels = listOf("m1"), hasApiKey = true)))

        val gepa = GepaPromptEvolver(reg, evoRepo)
        val dream = DreamCycleEngine(
            episodeRepo = epRepo,
            evolutionRepo = evoRepo,
            gepaEvolver = gepa,
            modelRegistry = reg,
            budgetStore = budgetStore,
            configProvider = { DreamConfig(dailyHttpAttemptCap = 6, minBatteryPercent = 40, requireCharging = true) },
            todayProvider = { "2027-01-02" }
        )

        // Seed 2 failures in research
        repeat(2) { i ->
            epRepo.recordEpisode(
                EpisodeRecord("e$i", "t$i", "research mcp tools", TaskClass.RESEARCH, RouteMode.SYS2_SIMPLE, outcomeStatus = "FAILED", errorClass = ErrorClass.MODEL_ERROR, errorDetail = "timeout", verifiedScore = 0f, isGuest = false)
            )
        }

        // 1. Guest lock blocks Dream Cycle
        assertFalse(dream.runOnce(isGuestLocked = true, batteryPercent = 90, isCharging = true).ran)
        // 2. Unplugged blocks Dream Cycle
        assertFalse(dream.runOnce(isGuestLocked = false, batteryPercent = 90, isCharging = false).ran)
        // 3. Low battery blocks Dream Cycle
        assertFalse(dream.runOnce(isGuestLocked = false, batteryPercent = 25, isCharging = true).ran)

        // 4. Charging + battery OK executes within strict HTTP attempt cap and labels single-key PROVISIONAL
        val out = dream.runOnce(isGuestLocked = false, batteryPercent = 85, isCharging = true, defaultModels = mapOf("groq" to "m1"))
        assertTrue(out.ran)
        assertTrue(out.insightsRecorded >= 1)
        assertTrue(out.httpAttemptsConsumed <= 6)
        assertEquals(JudgeMode.PROVISIONAL_SINGLE_KEY, out.gepaOutcome?.judgeMode)

        // 5. Simulate budget exhausted across restart
        budgetStore.saveBudget("2027-01-02", 6)
        val capped = dream.runOnce(isGuestLocked = false, batteryPercent = 85, isCharging = true, defaultModels = mapOf("groq" to "m1"))
        assertEquals(0, capped.httpAttemptsConsumed)

        // 6. Test snapshot rollback on regression
        val pv = evoRepo.listPromptVariants("researcher").firstOrNull()
        if (pv != null) {
            val promoted = pv.copy(status = VariantStatus.PROMOTED, promotedAtMs = 100L)
            evoRepo.upsertPromptVariant(promoted)
            repeat(5) { idx ->
                epRepo.recordEpisode(
                    EpisodeRecord("rb$idx", "rt$idx", "q", TaskClass.RESEARCH, RouteMode.SYS2_SIMPLE, promptVariantId = pv.variantId, outcomeStatus = "FAILED", verifiedScore = 0f, isGuest = false, createdAtMs = 200L + idx)
                )
            }
            val rolled = gepa.checkAndRollbackRegressions(epRepo.listEpisodes(100, false))
            assertTrue(pv.variantId in rolled)
            assertEquals(VariantStatus.ROLLED_BACK, evoRepo.getPromptVariant(pv.variantId)?.status)
        }
    }
}
