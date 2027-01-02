package com.rose.os

import com.rose.os.core.ai.AgentModelConfig
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.BanditModelRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ModelTarget
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.VaultKeyRef
import com.rose.os.core.memory.BrierCalibrationCalculator
import com.rose.os.core.memory.EpisodeRecord
import com.rose.os.core.memory.ErrorClass
import com.rose.os.core.memory.InMemoryEpisodeRepository
import com.rose.os.core.memory.RouteMode
import com.rose.os.core.memory.TaskClass
import com.rose.os.core.update.ReleaseUpdateChecker
import com.rose.os.core.update.SemVerComparator
import com.rose.os.core.update.UpdateCheckResult
import com.rose.os.platform.update.ApkDownloader
import com.rose.os.platform.update.ApkIntegrityVerifier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class Phase10ATest {

    @Test
    fun aiRouter_parsesUsageActualModelAndRetryAfter() = runTest {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse = when {
                url.contains("openrouter") -> HttpResponse(
                    code = 200,
                    body = """{"model":"qwen/qwen3-coder:free","usage":{"prompt_tokens":120,"completion_tokens":80,"total_tokens":200},"choices":[{"message":{"content":"ok"}}]}"""
                )
                url.contains("generativelanguage") -> HttpResponse(
                    code = 200,
                    body = """{"modelVersion":"gemini-2.5-flash","usageMetadata":{"promptTokenCount":50,"candidatesTokenCount":30,"totalTokenCount":80},"candidates":[{"content":{"parts":[{"text":"hi"}]}}]}"""
                )
                else -> HttpResponse(
                    code = 429,
                    body = """{"error":{"message":"rate limited"}}""",
                    headers = mapOf("Retry-After" to "120")
                )
            }
        }
        val orCfg = AiProviderConfig("or", "OR", AiProviderType.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1", "openrouter/free", "sk-or-test")
        val orRes = AiRouter(listOf(orCfg), transport).complete(listOf(ChatMessage("user", "test")))
        assertTrue(orRes.success)
        assertEquals("qwen/qwen3-coder:free", orRes.actualModel)
        assertEquals(200, orRes.totalTokens)

        val gemCfg = AiProviderConfig("gem", "Gem", AiProviderType.GEMINI_REST, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", "AIzaTest")
        val gemRes = AiRouter(listOf(gemCfg), transport).complete(listOf(ChatMessage("user", "test")))
        assertTrue(gemRes.success)
        assertEquals("gemini-2.5-flash", gemRes.actualModel)
        assertEquals(80, gemRes.totalTokens)

        val rlCfg = AiProviderConfig("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", "llama", "gsk_test")
        val rlRes = AiRouter(listOf(rlCfg), transport).complete(listOf(ChatMessage("user", "test")))
        assertFalse(rlRes.success)
        assertEquals(429, rlRes.httpCode)
        assertEquals(120L, rlRes.retryAfterSeconds)
    }

    @Test
    fun modelRegistry_enforcesHttpAttemptBudgetAnd429Cooldown() = runTest {
        val cooldowns = mutableMapOf<String, Long>()
        val httpHits = AtomicInteger(0)
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                httpHits.incrementAndGet()
                return if (url.contains("groq")) {
                    HttpResponse(429, """{"error":"slow down"}""", mapOf("Retry-After" to "300"))
                } else {
                    HttpResponse(503, """{"error":"busy"}""")
                }
            }
        }
        val reg = ModelRegistry(
            transport = transport,
            secretResolver = { "test-key" }
        ).apply {
            nowMsProvider = { 1_000_000L }
            onAccountRateLimited = { id, until -> cooldowns[id] = until }
            accountCooldownProvider = { id -> cooldowns[id] ?: 0L }
        }
        reg.replaceAccounts(
            listOf(
                ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k1"), hasApiKey = true),
                ProviderAccount("or", "OR", AiProviderType.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1", VaultKeyRef("k2"), hasApiKey = true)
            )
        )
        reg.setAgentConfig(
            AgentModelConfig(
                agentId = "planner",
                primaryTarget = ModelTarget("groq", "m1"),
                fallbackTargets = listOf(ModelTarget("or", "m2")),
                allowGlobalFallback = false
            )
        )
        var attemptsLeft = 2
        val res = reg.completeForAgent(
            agentId = "planner",
            messages = listOf(ChatMessage("user", "plan")),
            attemptBudgetCounter = { if (attemptsLeft > 0) { attemptsLeft--; true } else false }
        )
        assertFalse(res.success)
        assertEquals("HTTP_BUDGET_EXCEEDED", res.error)
        assertEquals(2, httpHits.get())
        assertEquals(1_300_000L, cooldowns["groq"])
    }

    @Test
    fun episodeStore_redactsSecretsExcludesGuestsAndComputesBrier() {
        val repo = InMemoryEpisodeRepository()
        repo.recordEpisode(
            EpisodeRecord("e1", "t1", "Use key sk-or-1234567890abcdef", TaskClass.CODER, RouteMode.SYS2_SIMPLE, outcomeStatus = "OK", predictedConf = 0.8f, verifiedScore = 1.0f, tokensEst = 400, latencyMs = 900L)
        )
        repo.recordEpisode(
            EpisodeRecord("e2", "t2", "guest secret query", TaskClass.GENERAL_CHAT, RouteMode.SYS2_SIMPLE, outcomeStatus = "OK", predictedConf = 0.9f, verifiedScore = 0.0f, isGuest = true)
        )
        repo.recordEpisode(
            EpisodeRecord("e3", "t3", "Open YouTube", TaskClass.FAST_TOOL, RouteMode.SYS1_SKILL, outcomeStatus = "OK", predictedConf = 1.0f, verifiedScore = 1.0f, tokensEst = 0, latencyMs = 120L)
        )
        val ownerList = repo.listEpisodes(includeGuest = false)
        assertEquals(2, ownerList.size)
        assertFalse(ownerList.any { it.goalText.contains("sk-or-1234567890abcdef") })

        val card = BrierCalibrationCalculator.scorecard(ownerList)
        assertEquals(2, card.totalEpisodes)
        assertEquals(0.5, card.sys1HitRate, 0.001)
        assertEquals(1.0, card.verifiedPassRate, 0.001)
        assertEquals(0.02, card.brierScore!!, 0.001) // ((0.8-1)^2 + (1-1)^2) / 2 = 0.02
        assertEquals(900L, card.estimatedTokensSaved)
        assertEquals(1, repo.deleteGuestEpisodes())
    }

    @Test
    fun banditRouter_keepsPrimaryAndWaitsForMinSamples() {
        val repo = InMemoryEpisodeRepository()
        val bandit = BanditModelRouter(repo, minSamplesToRank = 5)
        val aPrimary = ProviderAccount("p", "Primary", AiProviderType.OPENAI_COMPATIBLE, "https://a.test", VaultKeyRef("k"))
        val bBad = ProviderAccount("b", "Bad", AiProviderType.OPENAI_COMPATIBLE, "https://b.test", VaultKeyRef("k"))
        val cGood = ProviderAccount("c", "Good", AiProviderType.OPENAI_COMPATIBLE, "https://c.test", VaultKeyRef("k"))
        val list = listOf(aPrimary to "m1", bBad to "m2", cGood to "m3")

        // Cold start: order unchanged
        repeat(3) { bandit.recordOutcome("c", "m3", TaskClass.PLANNER, true, 500L, 100) }
        assertEquals("b", bandit.rankFallbacks(TaskClass.PLANNER, list)[1].first.accountId)

        // Once N >= 5 samples exist, stronger fallback beats failing fallback while primary stays index 0
        repeat(3) { bandit.recordOutcome("c", "m3", TaskClass.PLANNER, true, 500L, 100) }
        repeat(6) { bandit.recordOutcome("b", "m2", TaskClass.PLANNER, false, 8000L, 200) }
        val ranked = bandit.rankFallbacks(TaskClass.PLANNER, list)
        assertEquals("p", ranked[0].first.accountId)
        assertEquals("c", ranked[1].first.accountId)
        assertEquals("b", ranked[2].first.accountId)
    }

    @Test
    fun otaUpdater_semverEtagRedirectAndChecksumValidation() = runTest {
        assertTrue(SemVerComparator.compare("v10.0.0-genesis1", "9.0.0-helix1") > 0)
        assertTrue(SemVerComparator.compare("v10.0.0", "v10.0.0-genesis1") > 0)
        assertEquals(0, SemVerComparator.compare("v10.0.0-genesis1", "10.0.0-genesis1"))

        val fakeTransport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
                if (headers["If-None-Match"] == "\"etag-1\"") return HttpResponse(304, "", mapOf("ETag" to "\"etag-1\""))
                return HttpResponse(
                    code = 200,
                    headers = mapOf("ETag" to "\"etag-2\""),
                    body = """{"tag_name":"v10.1.0-genesis1","name":"v10.1","body":"notes","html_url":"https://github.com/aszone8511/ROSE-/releases/tag/v10.1.0-genesis1","assets":[{"name":"ROSE-OS-latest.apk","size":1234,"browser_download_url":"https://github.com/aszone8511/ROSE-/releases/download/v10.1.0-genesis1/ROSE-OS-latest.apk","digest":"sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"},{"name":"ROSE-OS-latest.apk.sha256","browser_download_url":"https://github.com/aszone8511/ROSE-/releases/download/v10.1.0-genesis1/ROSE-OS-latest.apk.sha256"}]}"""
                )
            }
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = HttpResponse(405, "{}")
        }
        val checker = ReleaseUpdateChecker(fakeTransport)
        assertTrue(checker.checkLatest("10.0.0-genesis1", "\"etag-1\"") is UpdateCheckResult.NotModified)
        val avail = checker.checkLatest("10.0.0-genesis1") as UpdateCheckResult.UpdateAvailable
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", avail.info.expectedSha256Hex)

        assertTrue(ApkDownloader.validateAssetUrl("https://release-assets.githubusercontent.com/file.apk").isSuccess)
        assertTrue(ApkDownloader.validateAssetUrl("https://evil.example.com/file.apk").isFailure)
        assertTrue(ApkDownloader.validateAssetUrl("http://github.com/file.apk").isFailure)
        assertFalse(ApkDownloader.shouldKeepAuthHeader("api.github.com", "release-assets.githubusercontent.com"))

        val tmp = File.createTempFile("rose-test-", ".apk")
        try {
            tmp.writeText("rose-apk-bytes")
            val good = ApkIntegrityVerifier.sha256Hex(tmp)
            assertTrue(ApkIntegrityVerifier.verifyChecksum(tmp, good).isSuccess)
            assertTrue(ApkIntegrityVerifier.verifyChecksum(tmp, "0".repeat(64)).isFailure)
            assertTrue(ApkIntegrityVerifier.verifyChecksum(tmp, null).isFailure)
            assertTrue(ApkIntegrityVerifier.verifyCertMatch("AA:BB:" + "00:".repeat(29) + "FF", "aabb" + "00".repeat(29) + "ff"))
            assertFalse(ApkIntegrityVerifier.verifyCertMatch("aa".repeat(32), "bb".repeat(32)))
        } finally {
            tmp.delete()
        }
    }
}
