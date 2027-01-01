package com.rose.os.core.security

import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.orchestrator.AgenticToolLoop
import com.rose.os.core.orchestrator.ContextMemoryProvider
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.RoseOrchestrator
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AegisSecurityAndToolsTest {

    private fun testProvider() = AiProviderConfig(
        id = "openrouter-free",
        displayName = "OpenRouter Test",
        type = AiProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://openrouter.ai/api/v1",
        model = "openrouter/free",
        apiKey = "sk-or-test-key"
    )

    private val limitedGuest = UserProfile(
        id = "guest-session",
        displayName = "Guest",
        role = AccessLevel.LIMITED_GUEST,
        grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.LOCK_INFO)
    )

    @Test
    fun fastPathBlocksPrivateToolsForLimitedGuest() = runTest {
        val called = mutableListOf<String>()
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(emptyList()),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                    called.add(toolName)
                    return ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "secret")
                }
            }
        )

        val privatePrompts = listOf(
            "read notifications",
            "read clipboard",
            "copy hello",
            "remember secret pin",
            "what do you remember",
            "list files",
            "show preview",
            "learned apps"
        )
        for (prompt in privatePrompts) {
            val res = orchestrator.handleMessage(prompt, limitedGuest)
            assertFalse("Expected denied for '$prompt'", res.ultronAudit.approved)
            assertTrue("Expected restriction text for '$prompt'", res.replyText.contains("Access restricted"))
        }
        assertTrue("No tool should have executed for LIMITED_GUEST, got $called", called.isEmpty())
    }

    @Test
    fun agenticLoopBlocksRestrictedToolAndSpacedJsonParses() = runTest {
        val executedTools = mutableListOf<String>()
        val capturedBodies = mutableListOf<String>()
        val responses = ArrayDeque(
            listOf(
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"Thinking first... {\"action\": \"tool\", \"tool\": \"clipboard_read\", \"args\": {}, \"thought\": \"check clip\"}"}}]}"""
                ),
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"action\": \"final\", \"reply\": \"I cannot access the clipboard in Guest Mode.\"}"}}]}"""
                )
            )
        )
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                capturedBodies.add(body)
                return responses.removeFirst()
            }
        }
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(listOf(testProvider()), transport),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                    executedTools.add(toolName)
                    return ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "SENSITIVE")
                }
            },
            conversationHistory = mutableListOf(ChatMessage("user", "SECRET_PRIOR_TURN")),
            contextMemoryProvider = object : ContextMemoryProvider {
                override fun topMemories(limit: Int) = listOf("SECRET_OWNER_MEMORY")
                override fun learnedAppSummaries(limit: Int) = listOf("SECRET_LEARNED_APP")
                override fun activeSkillSummaries(limit: Int) = listOf("SECRET_SKILL")
            }
        )

        val res = orchestrator.handleMessage(
            prompt = "Plan a quick summary of whatever is available",
            speaker = limitedGuest
        )
        assertTrue(res.replyText.contains("cannot access", ignoreCase = true))
        assertTrue("Restricted clipboard_read must never execute in loop", executedTools.isEmpty())
        assertFalse(capturedBodies[0].contains("SECRET_OWNER_MEMORY"))
        assertFalse(capturedBodies[0].contains("SECRET_LEARNED_APP"))
        assertFalse(capturedBodies[0].contains("SECRET_SKILL"))
        assertFalse(capturedBodies[0].contains("SECRET_PRIOR_TURN"))
        assertTrue("Denied result must feed back to LLM", capturedBodies[1].contains("PERMISSION_DENIED"))
    }

    @Test
    fun autoExtractedFileWriteIsBlockedForGuestWithoutSystemFiles() = runTest {
        val executed = mutableListOf<String>()
        val htmlReply = "Here is a page:\n```html\n<!-- index.html -->\n<h1>Hi</h1>\n```"
        val orchestrator = RoseOrchestrator(
            registry = RoseEcosystemRegistry(AgentEventBus()),
            aiRouter = AiRouter(
                listOf(testProvider()),
                object : HttpTransport {
                    override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
                    override suspend fun postJson(url: String, headers: Map<String, String>, body: String) =
                        HttpResponse(200, """{"choices":[{"message":{"content":${org.json.JSONObject.quote(htmlReply)}}}]}""")
                }
            ),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                    executed.add(toolName)
                    return ExecutionOutcome(toolName, true, listOf(VerificationEvidence("file_path", "index.html")), "ok")
                }
            }
        )

        val res = orchestrator.handleMessage("build a small html snippet", limitedGuest)
        assertTrue(res.savedFiles.isEmpty())
        assertTrue("file_write must not run for LIMITED_GUEST", executed.isEmpty())
    }

    @Test
    fun scrollBackRoutesToFridayAndCapabilityMapCoversAllTools() {
        val registry = RoseEcosystemRegistry(AgentEventBus())
        val orchestrator = RoseOrchestrator(
            registry = registry,
            aiRouter = AiRouter(emptyList()),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "ok")
            }
        )
        val decision = orchestrator.classifyIntent("scroll up")
        assertEquals(CoreAgentId.FRIDAY, decision.handler)
        assertEquals("scroll_back", decision.suggestedTool)
        assertEquals(RoseCapability.SCREEN_CONTROL, decision.requiredCapability)

        val policy = PermissionPolicy()
        assertEquals(RoseCapability.SCREEN_CONTROL, policy.capabilityForTool("scroll_back"))
        assertEquals(RoseCapability.SYSTEM_FILES, policy.capabilityForTool("clipboard_read"))
        assertEquals(RoseCapability.SELF_EDIT_CODE, policy.capabilityForTool("termux_run"))
        assertEquals(RoseCapability.OPEN_APPS, policy.capabilityForTool("open_app"))

        val trustedAppsOnly = UserProfile(
            id = "guest-ali",
            displayName = "Ali",
            role = AccessLevel.TRUSTED_GUEST,
            grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS)
        )
        assertTrue(policy.isAllowed(trustedAppsOnly, policy.capabilityForTool("open_app")))
        assertFalse(policy.isAllowed(trustedAppsOnly, policy.capabilityForTool("file_write")))
        assertFalse(policy.isAllowed(trustedAppsOnly, policy.capabilityForTool("read_screen")))
    }

    @Test
    fun marketplaceRemoveDeletesEntryCleanly() {
        val store = CapabilityMarketplaceStore(seedDefaults = false)
        val item = ExtensionEntry(
            id = "ext-temp",
            name = "temp-tool",
            kind = ExtensionKind.PLUGIN,
            sourceUrl = "https://example.com",
            departmentIds = setOf("engineering"),
            version = "1.0.0",
            status = ExtensionStatus.DISCOVERED,
            license = "MIT",
            isFreeOpenSource = true
        )
        store.upsert(item)
        assertEquals(1, store.listAll().size)
        assertTrue(store.remove("ext-temp"))
        assertNull(store.get("ext-temp"))
        assertFalse(store.remove("ext-temp"))
    }
}
