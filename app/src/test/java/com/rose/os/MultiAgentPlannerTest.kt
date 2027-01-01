package com.rose.os

import com.rose.os.core.agents.AgentMessageBus
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.VaultKeyRef
import com.rose.os.core.orchestrator.BalancedJsonExtractor
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.IndependentEvidenceVerifier
import com.rose.os.core.orchestrator.MultiAgentPlanExecutor
import com.rose.os.core.orchestrator.NodeStatus
import com.rose.os.core.orchestrator.TaskPlanValidator
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiAgentPlannerTest {

    @Test
    fun balancedJsonExtractor_ignoresProseBracesAndEscapedQuotes() {
        val raw = "Note {ignore me} here: {\"tool\":\"file_write\",\"args\":{\"content\":\"a } b \\\"c\\\"\"}} trailing {x}"
        val extracted = BalancedJsonExtractor.extract(raw, "tool")
        assertNotNull(extracted)
        assertTrue(extracted!!.startsWith("{\"tool\":\"file_write\""))
        assertTrue(extracted.endsWith("}}"))
    }

    @Test
    fun validator_rejectsCyclesAndUnknownDependencies() {
        val cyclic = """{"steps":[
            {"id":"a","agent":"planner","depends_on":["b"]},
            {"id":"b","agent":"researcher","depends_on":["a"]}
        ]}"""
        assertTrue(TaskPlanValidator.parseAndValidate("t1", "goal", cyclic).isFailure)

        val unknown = """{"steps":[{"id":"a","agent":"planner","depends_on":["ghost"]}]}"""
        assertTrue(TaskPlanValidator.parseAndValidate("t1", "goal", unknown).isFailure)
    }

    @Test
    fun executor_runsTopologically_appliesEvidence_andSkipsDownstreamOnFailure() = runTest {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String) =
                HttpResponse(200, """{"choices":[{"message":{"content":"Comparison report"}}]}""")
        }
        val reg = ModelRegistry(transport = transport, secretResolver = { "gsk_test1234567890" })
        reg.replaceAccounts(listOf(ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k"), discoveredModels = listOf("m1"))))
        val bus = AgentMessageBus()
        val eco = RoseEcosystemRegistry()
        val executedTools = mutableListOf<String>()

        val toolExec = object : ToolExecutor {
            override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
                executedTools.add(toolName)
                return when (toolName) {
                    "file_write" -> ExecutionOutcome(toolName, true, listOf(VerificationEvidence("file_path", arguments["path"].orEmpty())), "Saved")
                    "file_move" -> ExecutionOutcome(toolName, true, listOf(VerificationEvidence("file_moved_to", arguments["dest"].orEmpty())), "Moved")
                    else -> ExecutionOutcome(toolName, false, emptyList(), "boom", "TOOL_FAIL")
                }
            }
        }
        val verifier = object : IndependentEvidenceVerifier {
            override fun verifyFileExists(relativePath: String) = VerificationEvidence("disk_exists", relativePath)
            override fun verifyFileMoved(sourcePath: String, destPath: String) = listOf(VerificationEvidence("disk_moved", destPath))
        }

        val okJson = """{"steps":[
            {"id":"n1","title":"Compare","agent":"researcher","depends_on":[],"output_key":"cmp","instruction":"Compare"},
            {"id":"n2","title":"Save","agent":"memory_docs","tool":"file_write","args":{"path":"draft.md","content":"{{cmp}}"},"depends_on":["n1"],"verifier":"FILE_EXISTS"},
            {"id":"n3","title":"Move","agent":"memory_docs","tool":"file_move","args":{"source":"draft.md","dest":"projects/draft.md"},"depends_on":["n2"],"verifier":"FILE_LOCATION"}
        ]}"""
        val plan = TaskPlanValidator.parseAndValidate("t-ok", "Compare and save", okJson).getOrThrow()
        val exec = MultiAgentPlanExecutor(reg, bus, eco, toolExec, evidenceVerifier = verifier)
        val res = exec.execute(plan, defaultModels = mapOf("groq" to "m1"))
        assertTrue(res.success)
        assertEquals(3, res.verifiedCount)
        assertEquals(listOf("file_write", "file_move"), executedTools)
        assertTrue(bus.recentMessages(taskId = "t-ok").isNotEmpty())

        // Verify downstream skipped when tool guard blocks node
        val blockedJson = """{"steps":[
            {"id":"b1","title":"Shell","agent":"coder","tool":"termux_run","args":{"command":"ls"},"depends_on":[]},
            {"id":"b2","title":"After","agent":"verifier","depends_on":["b1"]}
        ]}"""
        val blockedPlan = TaskPlanValidator.parseAndValidate("t-blk", "Blocked", blockedJson).getOrThrow()
        val guarded = MultiAgentPlanExecutor(reg, bus, eco, toolExec, toolGuard = { "AUTH_REQUIRED" })
        val blkRes = guarded.execute(blockedPlan, defaultModels = mapOf("groq" to "m1"))
        assertFalse(blkRes.success)
        assertEquals(NodeStatus.AWAITING_AUTH, blkRes.plan.nodes[0].status)
        assertEquals(NodeStatus.SKIPPED, blkRes.plan.nodes[1].status)
    }
}
