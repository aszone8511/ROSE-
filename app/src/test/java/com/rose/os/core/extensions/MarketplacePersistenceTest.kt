package com.rose.os.core.extensions

import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketplacePersistenceTest {

    @Test
    fun marketplaceFlowsUpdateReactivelyAndSnapshotsRoundtripAfterRestart() {
        val store = CapabilityMarketplaceStore(seedDefaults = false)
        val entry = ExtensionEntry(
            id = "skill-alpha",
            name = "alpha",
            kind = ExtensionKind.SKILL,
            sourceUrl = "local://skills/alpha/SKILL.md",
            departmentIds = setOf("engineering"),
            version = "1.0.0",
            status = ExtensionStatus.DISCOVERED,
            license = "Apache-2.0",
            isFreeOpenSource = true,
            description = "Alpha helper"
        )
        store.upsert(entry)
        assertEquals(1, store.entriesFlow.value.size)

        val snap = store.saveSnapshot("v1-checkpoint")
        assertEquals(1, store.snapshotsFlow.value.size)
        store.transition("skill-alpha", ExtensionStatus.ANALYZED, "Audited")
        assertEquals(ExtensionStatus.ANALYZED, store.entriesFlow.value.first().status)

        // Simulate app restart with fresh store hydrated from persisted snapshots
        val restored = CapabilityMarketplaceStore(seedDefaults = false)
        restored.replaceSnapshots(listOf(snap))
        assertEquals(1, restored.snapshotsFlow.value.size)
        assertTrue(restored.rollback(snap.id))
        assertEquals(ExtensionStatus.DISCOVERED, restored.get("skill-alpha")?.status)
    }

    @Test
    fun githubSearchDetailedDistinguishesRateLimitErrorsFromEmptyResults() = runTest {
        val rateLimited = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) =
                HttpResponse(403, """{"message":"API rate limit exceeded"}""")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = HttpResponse(405, "{}")
        }
        val res = GitHubRepoClient(rateLimited).searchRepositoriesDetailed("android agent")
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("rate limit", ignoreCase = true) == true)
    }
}
