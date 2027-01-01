package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.UserProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextMemoryAndHistoryTest {

    private val owner = UserProfile("owner-raza", "Raza", AccessLevel.OWNER)

    private fun testProvider() = AiProviderConfig(
        id = "openrouter-free",
        displayName = "OpenRouter",
        type = AiProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://openrouter.ai/api/v1",
        model = "openrouter/free",
        apiKey = "sk-or-test"
    )

    @Test
    fun injectsLongTermMemoriesLearnedAppsAndActiveSkillsIntoAiSystemPrompt() = runTest {
        var capturedPayload = ""
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                capturedPayload = body
                return HttpResponse(200, """{"choices":[{"message":{"content":"Got it, focusing on your Friday exam!"}}]}""")
            }
        }
        val contextProvider = object : ContextMemoryProvider {
            override fun topMemories(limit: Int) = listOf("Physics exam is on Friday", "Prefer dark OLED themes")
            override fun learnedAppSummaries(limit: Int) = listOf("WhatsApp: Chats, Search, Send")
            override fun activeSkillSummaries(limit: Int) = listOf("study-planner: Breaks syllabus into daily blocks")
        }
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(listOf(testProvider()), transport),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "ok")
            },
            contextMemoryProvider = contextProvider,
            enableAgenticLoop = false
        )

        val res = orchestrator.handleMessage("Help me organize my week", owner)
        assertTrue(res.ultronAudit.approved)
        assertTrue(capturedPayload.contains("Physics exam is on Friday"))
        assertTrue(capturedPayload.contains("WhatsApp: Chats, Search, Send"))
        assertTrue(capturedPayload.contains("study-planner"))
    }

    @Test
    fun seedConversationHistoryPreservesContextAcrossRestarts() = runTest {
        var capturedPayload = ""
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                capturedPayload = body
                return HttpResponse(200, """{"choices":[{"message":{"content":"Adding a pricing section to Nova AI."}}]}""")
            }
        }
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(listOf(testProvider()), transport),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "ok")
            },
            enableAgenticLoop = false
        )
        orchestrator.seedConversationHistory(
            listOf(
                ChatMessage("user", "Build a website for Nova AI"),
                ChatMessage("assistant", "Saved index.html for Nova AI.")
            )
        )

        orchestrator.handleMessage("Add a pricing section", owner)
        assertTrue(capturedPayload.contains("Nova AI"))
    }

    @Test
    fun sensitiveActionReturnsConfirmableMetadataAndRunsAfterStrongAuth() = runTest {
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(emptyList()),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("termux_dispatched", "ls")), "Dispatched ls")
            }
        )

        val blocked = orchestrator.handleMessage("termux: ls -la", owner, strongAuthConfirmed = false)
        assertTrue(blocked.needsConfirmation)
        assertFalse(blocked.ultronAudit.approved)
        assertEquals("termux: ls -la", blocked.pendingPrompt)

        val approved = orchestrator.handleMessage(blocked.pendingPrompt!!, owner, strongAuthConfirmed = true)
        assertFalse(approved.needsConfirmation)
        assertTrue(approved.ultronAudit.approved)
        assertTrue(approved.replyText.contains("Dispatched ls"))
    }
}
