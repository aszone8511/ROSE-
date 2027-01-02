package com.rose.os

import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.evolution.EvolutionProposalManager
import com.rose.os.core.evolution.GitHubEvolutionClient
import com.rose.os.core.evolution.InMemoryEvolutionRepository
import com.rose.os.core.evolution.NoOpElevatedBridge
import com.rose.os.core.evolution.PromptVariant
import com.rose.os.core.evolution.ProposalStatus
import com.rose.os.core.evolution.SearchReplacePatch
import com.rose.os.core.evolution.VariantStatus
import com.rose.os.core.skills.CompiledSkill
import com.rose.os.core.skills.SkillSlot
import com.rose.os.core.skills.SkillStep
import com.rose.os.core.storage.BackupMemory
import com.rose.os.core.storage.RoseBackupBundle
import com.rose.os.core.storage.RoseBackupCodec
import com.rose.os.core.world.UiEdge
import com.rose.os.core.world.UiNode
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class Phase10ETest {

    private class FakeGitHubTransport(
        private val handler: (method: String, url: String, body: String?) -> HttpResponse
    ) : HttpTransport {
        val calls = mutableListOf<Pair<String, String>>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            calls.add("GET" to url)
            return handler("GET", url, null)
        }

        override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): HttpResponse {
            calls.add("POST" to url)
            return handler("POST", url, jsonBody)
        }

        override suspend fun putJson(url: String, headers: Map<String, String>, jsonBody: String): HttpResponse {
            calls.add("PUT" to url)
            return handler("PUT", url, jsonBody)
        }
    }

    @Test
    fun createAtomicDraftPrFollowsGitDataApiOrderingAndCreatesDraftPr() = runBlocking {
        val originalSource = """
            package com.rose.os.core.evolution
            class Sample {
                fun greeting() = "hello"
            }
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString(originalSource.toByteArray(Charsets.UTF_8))

        var capturedPrDraft = false
        var capturedRef = ""
        val transport = FakeGitHubTransport { method, url, body ->
            when {
                method == "GET" && url.endsWith("/git/ref/heads/main") ->
                    HttpResponse(200, """{"object":{"sha":"base-commit-1"}}""")
                method == "GET" && url.endsWith("/git/commits/base-commit-1") ->
                    HttpResponse(200, """{"tree":{"sha":"base-tree-1"}}""")
                method == "GET" && url.contains("/contents/app/src/main/java/com/rose/os/core/prompts/Sample.kt") ->
                    HttpResponse(200, """{"content":"$encoded"}""")
                method == "POST" && url.endsWith("/git/blobs") -> {
                    val b = JSONObject(body!!)
                    assertTrue(b.getString("content").contains("\"hi genesis\""))
                    HttpResponse(201, """{"sha":"blob-1"}""")
                }
                method == "POST" && url.endsWith("/git/trees") ->
                    HttpResponse(201, """{"sha":"tree-2"}""")
                method == "POST" && url.endsWith("/git/commits") ->
                    HttpResponse(201, """{"sha":"commit-2"}""")
                method == "POST" && url.endsWith("/git/refs") -> {
                    capturedRef = JSONObject(body!!).getString("ref")
                    HttpResponse(201, """{"ref":"$capturedRef"}""")
                }
                method == "POST" && url.endsWith("/pulls") -> {
                    val pr = JSONObject(body!!)
                    capturedPrDraft = pr.getBoolean("draft")
                    HttpResponse(201, """{"number":42,"html_url":"https://github.com/aszone8511/ROSE-/pull/42","head":{"sha":"commit-2"}}""")
                }
                else -> HttpResponse(404, """{"message":"unmocked $method $url"}""")
            }
        }

        val client = GitHubEvolutionClient(transport)
        val res = client.createAtomicDraftPr(
            owner = "aszone8511",
            repo = "ROSE-",
            baseBranch = "main",
            proposalId = "prop-001",
            title = "Improve greeting",
            body = "Rationale",
            patches = listOf(
                SearchReplacePatch(
                    path = "app/src/main/java/com/rose/os/core/prompts/Sample.kt",
                    status = "modified",
                    searchBlock = """fun greeting() = "hello"""",
                    replaceBlock = """fun greeting() = "hi genesis""""
                )
            ),
            pat = "test-token"
        )

        assertTrue(res.isSuccess)
        val pr = res.getOrThrow()
        assertEquals(42, pr.prNumber)
        assertEquals("commit-2", pr.headSha)
        assertTrue(capturedPrDraft)
        assertEquals("refs/heads/rose-evo/prop-001", capturedRef)

        val expectedOrder = listOf(
            "GET" to "/git/ref/heads/main",
            "GET" to "/git/commits/base-commit-1",
            "GET" to "/contents/",
            "POST" to "/git/blobs",
            "POST" to "/git/trees",
            "POST" to "/git/commits",
            "POST" to "/git/refs",
            "POST" to "/pulls"
        )
        assertEquals(expectedOrder.size, transport.calls.size)
        expectedOrder.forEachIndexed { idx, (m, suffix) ->
            assertEquals(m, transport.calls[idx].first)
            assertTrue("Step $idx expected '$suffix' in ${transport.calls[idx].second}", transport.calls[idx].second.contains(suffix))
        }
    }

    @Test
    fun createAtomicDraftPrRejectsDisallowedFilesAndNonUniqueSearchBlocks() = runBlocking {
        var callsMade = 0
        val allowlistTransport = FakeGitHubTransport { _, _, _ ->
            callsMade++
            HttpResponse(200, "{}")
        }
        val client = GitHubEvolutionClient(allowlistTransport)

        for (blocked in listOf(
            "app/build.gradle.kts",
            "app/src/main/AndroidManifest.xml",
            "app/src/test/java/com/rose/os/Phase10ATest.kt"
        )) {
            val status = if (blocked.startsWith("app/src/test/")) "modified" else "modified"
            val r = client.createAtomicDraftPr("a", "b", "main", "p", "t", "b", listOf(
                SearchReplacePatch(blocked, status, "a", "b")
            ), "tok")
            assertTrue("Expected blocked for $blocked", r.isFailure)
            assertTrue(r.exceptionOrNull() is SecurityException)
        }
        assertEquals(0, callsMade)

        val dupText = "dup()\ndup()\n"
        val dupB64 = Base64.getEncoder().encodeToString(dupText.toByteArray(Charsets.UTF_8))
        val matchTransport = FakeGitHubTransport { method, url, _ ->
            when {
                method == "GET" && url.endsWith("/git/ref/heads/main") -> HttpResponse(200, """{"object":{"sha":"c1"}}""")
                method == "GET" && url.endsWith("/git/commits/c1") -> HttpResponse(200, """{"tree":{"sha":"t1"}}""")
                method == "GET" && url.contains("/contents/") -> HttpResponse(200, """{"content":"$dupB64"}""")
                else -> HttpResponse(500, "{}")
            }
        }
        val matchClient = GitHubEvolutionClient(matchTransport)
        val zeroMatch = matchClient.createAtomicDraftPr("a", "b", "main", "p1", "t", "b", listOf(
            SearchReplacePatch("app/src/main/java/com/rose/os/core/prompts/Sample.kt", "modified", "absent()", "new()")
        ), "tok")
        assertTrue(zeroMatch.isFailure)
        assertTrue(zeroMatch.exceptionOrNull()!!.message!!.contains("0 time(s)"))

        val twoMatches = matchClient.createAtomicDraftPr("a", "b", "main", "p2", "t", "b", listOf(
            SearchReplacePatch("app/src/main/java/com/rose/os/core/prompts/Sample.kt", "modified", "dup()", "new()")
        ), "tok")
        assertTrue(twoMatches.isFailure)
        assertTrue(twoMatches.exceptionOrNull()!!.message!!.contains("2 time(s)"))
    }

    @Test
    fun mergeIfCiGreenEnforcesBiometricHeadShaAndGreenConclusion() = runBlocking {
        var livePrSha = "sha-good"
        var ciSha = "sha-good"
        var ciConclusion = "success"
        var mergeCalled = false

        val transport = FakeGitHubTransport { method, url, body ->
            when {
                method == "GET" && url.endsWith("/pulls/7") ->
                    HttpResponse(200, """{"head":{"sha":"$livePrSha","ref":"rose-evo/p7"}}""")
                method == "GET" && url.contains("/actions/runs?branch=rose-evo/p7") ->
                    HttpResponse(200, """{"workflow_runs":[{"head_sha":"$ciSha","status":"completed","conclusion":"$ciConclusion","html_url":"https://ci/run/1"}]}""")
                method == "PUT" && url.endsWith("/pulls/7/merge") -> {
                    mergeCalled = true
                    assertEquals("sha-good", JSONObject(body!!).getString("sha"))
                    HttpResponse(200, """{"merged":true}""")
                }
                else -> HttpResponse(404, "{}")
            }
        }
        val client = GitHubEvolutionClient(transport)

        val noBio = client.mergeIfCiGreen("o", "r", 7, "sha-good", "tok", biometricApproved = false)
        assertTrue(noBio.isFailure)
        assertFalse(mergeCalled)

        livePrSha = "sha-drifted"
        val drifted = client.mergeIfCiGreen("o", "r", 7, "sha-good", "tok", biometricApproved = true)
        assertTrue(drifted.isFailure)
        assertFalse(mergeCalled)

        livePrSha = "sha-good"
        ciSha = "sha-old"
        val staleCi = client.mergeIfCiGreen("o", "r", 7, "sha-good", "tok", biometricApproved = true)
        assertTrue(staleCi.isFailure)
        assertFalse(mergeCalled)

        ciSha = "sha-good"
        ciConclusion = "failure"
        val redCi = client.mergeIfCiGreen("o", "r", 7, "sha-good", "tok", biometricApproved = true)
        assertTrue(redCi.isFailure)
        assertFalse(mergeCalled)

        ciConclusion = "success"
        val green = client.mergeIfCiGreen("o", "r", 7, "sha-good", "tok", biometricApproved = true)
        assertTrue(green.isSuccess)
        assertTrue(mergeCalled)
    }

    @Test
    fun proposalManagerTracksLifecycleAndElevatedBridgeRemainsDisabledByDefault() = runBlocking {
        val repo = InMemoryEvolutionRepository()
        val bridge = NoOpElevatedBridge()
        assertFalse(bridge.isEnabledByOwner)
        assertFalse(bridge.isAvailable)

        val transport = FakeGitHubTransport { method, url, _ ->
            when {
                method == "GET" && url.endsWith("/git/ref/heads/main") -> HttpResponse(200, """{"object":{"sha":"c1"}}""")
                method == "GET" && url.endsWith("/git/commits/c1") -> HttpResponse(200, """{"tree":{"sha":"t1"}}""")
                method == "POST" && url.endsWith("/git/blobs") -> HttpResponse(201, """{"sha":"b1"}""")
                method == "POST" && url.endsWith("/git/trees") -> HttpResponse(201, """{"sha":"t2"}""")
                method == "POST" && url.endsWith("/git/commits") -> HttpResponse(201, """{"sha":"c2"}""")
                method == "POST" && url.endsWith("/git/refs") -> HttpResponse(201, """{"ref":"refs/heads/rose-evo/p-new"}""")
                method == "POST" && url.endsWith("/pulls") -> HttpResponse(201, """{"number":9,"html_url":"https://gh/9","head":{"sha":"c2"}}""")
                method == "GET" && url.endsWith("/pulls/9") -> HttpResponse(200, """{"head":{"sha":"c2","ref":"rose-evo/p-new"}}""")
                method == "GET" && url.contains("/actions/runs") -> HttpResponse(200, """{"workflow_runs":[{"head_sha":"c2","status":"completed","conclusion":"success","html_url":"https://ci/9"}]}""")
                method == "PUT" && url.endsWith("/pulls/9/merge") -> HttpResponse(200, """{"merged":true}""")
                else -> HttpResponse(404, "{}")
            }
        }
        val manager = EvolutionProposalManager(
            evolutionRepo = repo,
            githubClient = GitHubEvolutionClient(transport),
            repoSlugProvider = { "aszone8511/ROSE-" },
            patProvider = { "tok" }
        )
        assertFalse(manager.elevatedBridge.isEnabledByOwner)

        val created = manager.submitTier3Proposal(
            proposalId = "p-new",
            title = "Add evolution unit test",
            rationale = "Verifies helper behavior",
            patches = listOf(
                SearchReplacePatch(
                    path = "app/src/test/java/com/rose/os/evolution/AddedCheckTest.kt",
                    status = "added",
                    replaceBlock = "package com.rose.os.evolution\nclass AddedCheckTest\n"
                )
            )
        ).getOrThrow()
        assertEquals(ProposalStatus.PENDING, created.status)

        val polled = manager.refreshProposalCi("p-new").getOrThrow()
        assertEquals("SUCCESS", polled.ciStatus)

        assertTrue(manager.approveAndMerge("p-new", biometricApproved = false).isFailure)
        assertTrue(manager.approveAndMerge("p-new", biometricApproved = true).isSuccess)
        assertEquals(ProposalStatus.APPROVED, repo.getProposal("p-new")!!.status)
    }

    @Test
    fun backupCodecDecodesV1AndRoundTripsV2ExcludingSensitiveEdgesAndSecrets() {
        val v1Json = """
            {
              "schemaVersion": 1,
              "includesSecrets": false,
              "exportedAtMs": 1700000000000,
              "memories": [{"category":"user","content":"Legacy note","createdAtMs":10}],
              "learnedApps": [],
              "lessons": [],
              "users": [],
              "extensions": []
            }
        """.trimIndent()
        val decodedV1 = RoseBackupCodec.decode(v1Json).getOrThrow()
        assertEquals(1, decodedV1.schemaVersion)
        assertEquals("Legacy note", decodedV1.memories[0].content)
        assertTrue(decodedV1.compiledSkills.isEmpty())
        assertTrue(decodedV1.uiNodes.isEmpty())
        assertTrue(decodedV1.uiEdges.isEmpty())
        assertTrue(decodedV1.promptVariants.isEmpty())

        val bundleV2 = RoseBackupBundle(
            exportedAtMs = 1700000000100L,
            memories = listOf(BackupMemory("pref", "Dark mode", 20L)),
            compiledSkills = listOf(
                CompiledSkill(
                    skillId = "sk-1",
                    name = "Search Settings",
                    intentPattern = "open {section} settings",
                    packageName = "com.android.settings",
                    slots = listOf(SkillSlot("section", "settings tab", "wifi")),
                    steps = listOf(SkillStep(0, "tap_element", "text:{section}", settleTimeoutMs = 600L)),
                    successCount = 3
                )
            ),
            uiNodes = listOf(UiNode("node-a", "com.example.app", "Main", "sig-a", listOf("Home"), visitCount = 4)),
            uiEdges = listOf(
                UiEdge("edge-safe", "com.example.app", "node-a", "node-b", "tap_element", "id:next", isSensitive = false),
                UiEdge("edge-pay", "com.example.app", "node-a", "node-c", "tap_element", "text:Pay", isSensitive = true)
            ),
            promptVariants = listOf(
                PromptVariant(
                    variantId = "pv-1",
                    agentId = "planner",
                    instructions = "Plan concisely and verify outputs.",
                    status = VariantStatus.PROMOTED,
                    paretoActive = true
                )
            )
        )

        val encoded = RoseBackupCodec.encode(bundleV2)
        assertTrue(Regex("\"schemaVersion\"\\s*:\\s*2").containsMatchIn(encoded))
        assertFalse(encoded.contains("edge-pay"))
        assertFalse(encoded.contains("text:Pay"))
        assertTrue(encoded.contains("edge-safe"))

        val decoded = RoseBackupCodec.decode(encoded).getOrThrow()
        assertEquals(2, decoded.schemaVersion)
        assertEquals(1, decoded.compiledSkills.size)
        assertEquals("sk-1", decoded.compiledSkills[0].skillId)
        assertEquals(1, decoded.uiNodes.size)
        assertEquals(1, decoded.uiEdges.size)
        assertEquals("edge-safe", decoded.uiEdges[0].edgeId)
        assertEquals(1, decoded.promptVariants.size)
        assertEquals(VariantStatus.PROMOTED, decoded.promptVariants[0].status)
    }
}
