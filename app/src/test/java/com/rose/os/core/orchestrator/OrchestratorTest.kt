package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.ai.SelfImprovementEngine
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTransport(
    private val responder: (url: String, body: String) -> HttpResponse
) : HttpTransport {
    val calls = mutableListOf<Pair<String, String>>()
    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
        calls.add(url to body)
        return responder(url, body)
    }
    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
        return HttpResponse(200, "{}")
    }
}

class OrchestratorTest {

    private val owner = UserProfile(id = "owner-raza", displayName = "Raza", role = AccessLevel.OWNER)

    @Test
    fun simpleCommandsRouteToFridayFastPath() {
        val registry = RoseEcosystemRegistry()
        val orchestrator = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList(), FakeTransport { _, _ -> HttpResponse(500, "{}") }),
            toolExecutor = FakeToolExecutor()
        )

        val decision = orchestrator.classifyIntent("Open YouTube right now")
        assertEquals(CoreAgentId.FRIDAY, decision.handler)
        assertEquals("open_app", decision.suggestedTool)
    }

    @Test
    fun complexMultiStepGoalsRouteToJarvisPlanner() {
        val registry = RoseEcosystemRegistry()
        val orchestrator = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList(), FakeTransport { _, _ -> HttpResponse(500, "{}") }),
            toolExecutor = FakeToolExecutor()
        )

        val decision = orchestrator.classifyIntent(
            "Research the best free AI agent frameworks on GitHub, compare them, and design a full upgrade plan for ROSE"
        )
        assertEquals(CoreAgentId.JARVIS, decision.handler)
    }

    @Test
    fun auditCommandsRouteToUltron() {
        val registry = RoseEcosystemRegistry()
        val orchestrator = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList(), FakeTransport { _, _ -> HttpResponse(500, "{}") }),
            toolExecutor = FakeToolExecutor()
        )

        val decision = orchestrator.classifyIntent("ULTRON, audit all installed integrations and find problems")
        assertEquals(CoreAgentId.ULTRON, decision.handler)
    }

    @Test
    fun ultronRejectsUnverifiedExecutionEvenWhenCommandClaimsSuccess() {
        val verifier = UltronVerifier()
        val audit = verifier.verify(
            ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = true,
                evidence = emptyList(),
                outputSummary = "Opened WhatsApp"
            )
        )
        assertFalse(audit.approved)
        assertTrue(audit.findings.any { it.contains("evidence", ignoreCase = true) })

        val verified = verifier.verify(
            ExecutionOutcome(
                toolName = "open_app",
                claimedSuccess = true,
                evidence = listOf(VerificationEvidence("foreground_package", "com.whatsapp")),
                outputSummary = "Opened WhatsApp"
            )
        )
        assertTrue(verified.approved)
    }

    @Test
    fun aiRouterUsesFreeProvidersAndReportsTransparentlyWhenUnconfigured() = runTest {
        val emptyRouter = AiRouter(emptyList(), FakeTransport { _, _ -> HttpResponse(200, "{}") })
        val missingResult = emptyRouter.complete(listOf(ChatMessage("user", "Hello")))
        assertFalse(missingResult.success)
        assertTrue(missingResult.text.contains("No cloud AI provider", ignoreCase = true))

        val transport = FakeTransport { url, _ ->
            if (url.contains("openrouter")) {
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"Hi Raza! Ready to deploy."}}]}"""
                )
            } else {
                HttpResponse(429, """{"error":"rate limit"}""")
            }
        }
        val router = AiRouter(
            configs = listOf(
                AiProviderConfig(
                    id = "groq-free",
                    displayName = "Groq Free",
                    type = AiProviderType.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.groq.com/openai/v1",
                    model = "llama-3.3-70b-versatile",
                    apiKey = "test-key-1",
                    isFreeTier = true,
                    priority = 1
                ),
                AiProviderConfig(
                    id = "openrouter-free",
                    displayName = "OpenRouter Free",
                    type = AiProviderType.OPENAI_COMPATIBLE,
                    baseUrl = "https://openrouter.ai/api/v1",
                    model = "meta-llama/llama-3.3-70b-instruct:free",
                    apiKey = "test-key-2",
                    isFreeTier = true,
                    priority = 2
                )
            ),
            transport = transport
        )

        val result = router.complete(listOf(ChatMessage("user", "Hello ROSE")))
        assertTrue(result.success)
        assertEquals("openrouter-free", result.providerId)
        assertEquals("Hi Raza! Ready to deploy.", result.text)
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun orchestratorRunsJarvisToDepartmentToUltronFlowAndRecordsLessonsOnFailure() = runTest {
        val bus = AgentEventBus()
        val registry = RoseEcosystemRegistry(bus)
        val lessons = SelfImprovementEngine()
        val transport = FakeTransport { _, _ ->
            HttpResponse(200, """{"choices":[{"message":{"content":"Plan ready: inspect repo then test."}}]}""")
        }
        val router = AiRouter(
            configs = listOf(
                AiProviderConfig(
                    id = "openrouter-free",
                    displayName = "OpenRouter Free",
                    type = AiProviderType.OPENAI_COMPATIBLE,
                    baseUrl = "https://openrouter.ai/api/v1",
                    model = "openrouter/free",
                    apiKey = "sk-or-test-key",
                    isFreeTier = true,
                    priority = 1
                )
            ),
            transport = transport
        )
        val orchestrator = RoseOrchestrator(
            registry = registry,
            aiRouter = router,
            toolExecutor = FakeToolExecutor(failNext = true),
            selfImprovement = lessons
        )

        val response = orchestrator.handleMessage("Open Camera now", owner)
        assertEquals(CoreAgentId.FRIDAY, response.routedTo)
        assertFalse(response.ultronAudit.approved)
        assertTrue(lessons.lessons().isNotEmpty())
        assertTrue(bus.recentEvents().any { it.fromNodeId == "ultron" || it.toNodeId == "ultron" })
    }
}

private class FakeToolExecutor(private val failNext: Boolean = false) : ToolExecutor {
    override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
        return if (failNext) {
            ExecutionOutcome(
                toolName = toolName,
                claimedSuccess = false,
                evidence = emptyList(),
                outputSummary = "Permission denied: enable accessibility",
                error = "MISSING_PERMISSION"
            )
        } else {
            ExecutionOutcome(
                toolName = toolName,
                claimedSuccess = true,
                evidence = listOf(VerificationEvidence("action_verified", toolName)),
                outputSummary = "Executed $toolName"
            )
        }
    }
}
