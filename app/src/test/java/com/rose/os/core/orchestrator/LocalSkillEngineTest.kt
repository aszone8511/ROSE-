package com.rose.os.core.orchestrator

import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSkillEngineTest {

    @Test
    fun safeMathEvaluatorComputesExpressionsWithoutEval() {
        assertEquals(1200.0, SafeMathEvaluator.evaluate("25 * 48")!!, 0.0001)
        assertEquals(14.0, SafeMathEvaluator.evaluate("2 + 3 * 4")!!, 0.0001)
        assertEquals(20.0, SafeMathEvaluator.evaluate("(2 + 3) * 4")!!, 0.0001)
        assertEquals(5.5, SafeMathEvaluator.evaluate("11 / 2")!!, 0.0001)
        assertNull(SafeMathEvaluator.evaluate("hello world"))
        assertNull(SafeMathEvaluator.evaluate("10 / 0"))
    }

    @Test
    fun classifyIntentSupportsTapScrollTypeBackHomeClipboardNotificationsAndMath() {
        val registry = RoseEcosystemRegistry()
        val orch = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList(), object : HttpTransport {
                override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
                override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = HttpResponse(200, "{}")
            }),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", toolName)), "ok")
            }
        )

        assertEquals("tap_element", orch.classifyIntent("tap Send").suggestedTool)
        assertEquals("scroll_screen", orch.classifyIntent("scroll down").suggestedTool)
        assertEquals("type_text", orch.classifyIntent("type hello Raza").suggestedTool)
        assertEquals("press_back", orch.classifyIntent("go back").suggestedTool)
        assertEquals("press_home", orch.classifyIntent("go home").suggestedTool)
        assertEquals("notifications_read", orch.classifyIntent("read my notifications").suggestedTool)
        assertEquals("clipboard_read", orch.classifyIntent("read clipboard").suggestedTool)
        assertEquals("device_status", orch.classifyIntent("check battery and storage").suggestedTool)
        assertEquals("remember_fact", orch.classifyIntent("remember my exam is on Friday").suggestedTool)
        assertEquals("recall_memory", orch.classifyIntent("what do you remember").suggestedTool)
        assertEquals("calculate", orch.classifyIntent("what is 25 * 48").suggestedTool)
    }

    @Test
    fun offlineOrchestratorAnswersMathAndEcosystemQuestionsWithoutApiKey() = runTest {
        val registry = RoseEcosystemRegistry()
        val owner = UserProfile("owner-raza", "Raza", AccessLevel.OWNER)
        val orch = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList(), object : HttpTransport {
                override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
                override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = HttpResponse(200, "{}")
            }),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                    val expr = arguments["expression"].orEmpty()
                    val value = SafeMathEvaluator.evaluate(expr)
                    return if (value != null) {
                        ExecutionOutcome(
                            toolName = toolName,
                            claimedSuccess = true,
                            evidence = listOf(VerificationEvidence("math_result", value.toString())),
                            outputSummary = "$expr = ${if (value % 1.0 == 0.0) value.toLong() else value}"
                        )
                    } else {
                        ExecutionOutcome(toolName, false, emptyList(), "Invalid expression", "INVALID_MATH")
                    }
                }
            }
        )

        val result = orch.handleMessage("calculate 12 * 12", owner)
        assertEquals(CoreAgentId.FRIDAY, result.routedTo)
        assertTrue(result.ultronAudit.approved)
        assertTrue(result.replyText.contains("144"))
    }

    @Test
    fun aiRouterTestConnectionReportsProviderStatusAndLatency() = runTest {
        val cfg = AiProviderConfig(
            id = "openrouter-free",
            displayName = "OpenRouter Free",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "meta-llama/llama-3.3-70b-instruct:free",
            apiKey = "test-key",
            isFreeTier = true,
            priority = 1
        )
        val router = AiRouter(listOf(cfg), object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String) =
                HttpResponse(200, """{"choices":[{"message":{"content":"PONG"}}]}""")
        })
        val res = router.testProvider(cfg)
        assertTrue(res.success)
        assertNotNull(res.text)
        assertTrue(res.text.contains("PONG"))
    }
}
