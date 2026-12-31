package com.rose.os.core.orchestrator

import com.rose.os.core.agents.AgentEventBus
import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgenticToolLoopTest {

    private fun testProvider() = AiProviderConfig(
        id = "openrouter-free",
        displayName = "OpenRouter Test",
        type = AiProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://openrouter.ai/api/v1",
        model = "openrouter/free",
        apiKey = "sk-or-test-key"
    )

    @Test
    fun reactLoopExecutesToolVerifiesAndEmitsLiveProgress() = runTest {
        val requests = mutableListOf<String>()
        val responses = ArrayDeque(
            listOf(
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"```json\n{\"action\":\"tool\",\"tool\":\"file_write\",\"args\":{\"path\":\"index.html\",\"content\":\"<h1>Hi</h1>\"},\"thought\":\"Create landing page file\"}\n```"}}]}"""
                ),
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"action\":\"final\",\"reply\":\"Created index.html successfully.\"}"}}]}"""
                )
            )
        )
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                requests.add(body)
                return responses.removeFirst()
            }
        }
        val toolCalls = mutableListOf<Pair<String, Map<String, String>>>()
        val executor = object : ToolExecutor {
            override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                toolCalls.add(toolName to arguments)
                return ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(VerificationEvidence("file_bytes", "11")),
                    outputSummary = "Saved index.html (11 bytes)"
                )
            }
        }
        val progressEvents = mutableListOf<TaskRunStep>()
        val registry = RoseEcosystemRegistry(AgentEventBus())
        val loop = AgenticToolLoop(
            aiRouter = AiRouter(listOf(testProvider()), transport),
            toolExecutor = executor,
            registry = registry,
            maxRounds = 4
        )

        val result = loop.run(
            userPrompt = "Build a landing page",
            core = CoreAgentId.JARVIS,
            department = registry.departmentById("engineering")!!,
            systemPrompt = "You are JARVIS.",
            onProgress = { progressEvents.add(it) }
        )

        assertTrue(result.success)
        assertEquals("Created index.html successfully.", result.replyText)
        assertEquals(1, toolCalls.size)
        assertEquals("file_write", toolCalls.first().first)
        assertEquals("index.html", toolCalls.first().second["path"])
        assertEquals(1, result.toolOutcomes.size)
        assertTrue(progressEvents.any { it.label.contains("file_write") })
        assertTrue(progressEvents.any { it.status == TaskStepStatus.DONE })
        // Second LLM call must include verified tool result feedback
        assertTrue(requests[1].contains("Saved index.html"))
    }

    @Test
    fun reactLoopInjectsLiveMidTaskUserSteering() = runTest {
        val requests = mutableListOf<String>()
        val responses = ArrayDeque(
            listOf(
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"action\":\"tool\",\"tool\":\"device_status\",\"args\":{},\"thought\":\"Check phone\"}"}}]}"""
                ),
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"action\":\"final\",\"reply\":\"Switched theme to crimson as requested.\"}"}}]}"""
                )
            )
        )
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                requests.add(body)
                return responses.removeFirst()
            }
        }
        val steeringQueue = ArrayDeque(listOf("Actually make the hero section crimson red!"))
        val registry = RoseEcosystemRegistry(AgentEventBus())
        val progressEvents = mutableListOf<TaskRunStep>()
        val loop = AgenticToolLoop(
            aiRouter = AiRouter(listOf(testProvider()), transport),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "Battery 80%")
            },
            registry = registry,
            maxRounds = 4
        )

        val result = loop.run(
            userPrompt = "Build portfolio page",
            core = CoreAgentId.JARVIS,
            department = registry.departmentById("design")!!,
            systemPrompt = "You are JARVIS.",
            drainSteering = {
                if (steeringQueue.isNotEmpty()) listOf(steeringQueue.removeFirst()) else emptyList()
            },
            onProgress = { progressEvents.add(it) }
        )

        assertTrue(result.success)
        assertTrue(requests.first().contains("crimson red"))
        assertTrue(progressEvents.any { it.status == TaskStepStatus.STEER })
    }

    @Test
    fun reactLoopRespectsMaxRoundsCapAndPlainTextFallback() = runTest {
        val alwaysTool = HttpResponse(
            200,
            """{"choices":[{"message":{"content":"{\"action\":\"tool\",\"tool\":\"device_status\",\"args\":{},\"thought\":\"Loop again\"}"}}]}"""
        )
        var calls = 0
        val capLoop = AgenticToolLoop(
            aiRouter = AiRouter(listOf(testProvider()), object : HttpTransport {
                override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
                override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                    calls++
                    return alwaysTool
                }
            }),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("ok", "1")), "ok")
            },
            registry = RoseEcosystemRegistry(AgentEventBus()),
            maxRounds = 2
        )
        val capRes = capLoop.run(
            "Do endless check",
            CoreAgentId.JARVIS,
            RoseEcosystemRegistry(AgentEventBus()).departments.first(),
            "sys"
        )
        assertEquals(2, calls)
        assertTrue(capRes.replyText.contains("step limit", ignoreCase = true) || capRes.toolOutcomes.size == 2)

        // Plain-text fallback when model ignores JSON protocol
        val plainLoop = AgenticToolLoop(
            aiRouter = AiRouter(listOf(testProvider()), object : HttpTransport {
                override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
                override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                    return HttpResponse(200, """{"choices":[{"message":{"content":"Hello Raza, here is a plain reply."}}]}""")
                }
            }),
            toolExecutor = object : ToolExecutor {
                override suspend fun execute(toolName: String, arguments: Map<String, String>) =
                    ExecutionOutcome(toolName, false, emptyList(), "unused")
            },
            registry = RoseEcosystemRegistry(AgentEventBus()),
            maxRounds = 3
        )
        val plainRes = plainLoop.run(
            "Hi",
            CoreAgentId.JARVIS,
            RoseEcosystemRegistry(AgentEventBus()).departments.first(),
            "sys"
        )
        assertTrue(plainRes.success)
        assertEquals("Hello Raza, here is a plain reply.", plainRes.replyText)
        assertTrue(plainRes.toolOutcomes.isEmpty())
    }
}
